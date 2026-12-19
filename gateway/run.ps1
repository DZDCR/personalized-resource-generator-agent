param(
    [string]$Profile = ""
)

$ErrorActionPreference = 'Stop'
$appDir = (Get-Location).Path
Set-Location $appDir

# Use JDK 21 like the backend. The enforcer plugin also rejects JDK 22+.
function Get-JdkMajorVersion {
    param([string]$JdkHome)
    $release = Join-Path $JdkHome 'release'
    if (Test-Path $release) {
        $line = Select-String -Path $release -Pattern '^JAVA_VERSION="([^"]+)"' | Select-Object -First 1
        if ($line) {
            $value = $line.Matches[0].Groups[1].Value
            if ($value -match '^1\.(\d+)') { return [int]$Matches[1] }
            if ($value -match '^(\d+)') { return [int]$Matches[1] }
        }
    }
    $exe = Join-Path $JdkHome 'bin\java.exe'
    if (-not (Test-Path $exe)) { return 0 }
    $out = & $exe -version 2>&1 | Select-Object -First 1
    if ("$out" -match 'version "(\d+)') { return [int]$Matches[1] }
    return 0
}

function Resolve-Jdk21 {
    $candidates = New-Object System.Collections.Generic.List[string]
    foreach ($envName in 'JAVA_HOME_21_X64', 'JAVA_HOME') {
        $value = [Environment]::GetEnvironmentVariable($envName)
        if ($value) { $candidates.Add($value) }
    }
    $patterns = @(
        'C:\Program Files\Eclipse Adoptium\jdk-21*',
        'C:\Program Files\Java\jdk-21*',
        'C:\Program Files\Microsoft\jdk-21*',
        (Join-Path $env:LOCALAPPDATA 'Programs\Eclipse Adoptium\jdk-21*'),
        (Join-Path $env:USERPROFILE '.jdks\*21*')
    )
    foreach ($pattern in $patterns) {
        Get-ChildItem -Path $pattern -Directory -ErrorAction SilentlyContinue |
            ForEach-Object { $candidates.Add($_.FullName) }
    }
    foreach ($candidate in $candidates) {
        if ((Get-JdkMajorVersion $candidate) -eq 21) { return $candidate }
    }
    return $null
}

$jdk21 = Resolve-Jdk21
if (-not $jdk21) {
    Write-Host "[ERROR] JDK 21 was not found. Gateway requires JDK 21." -ForegroundColor Red
    exit 1
}
$env:JAVA_HOME = $jdk21
$env:PATH = (Join-Path $jdk21 'bin') + ';' + $env:PATH
Write-Host "Using JDK 21: $jdk21"

if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) {
    Write-Host "[ERROR] mvn was not found. Please install Maven 3.9+ and add it to PATH." -ForegroundColor Red
    exit 1
}

Write-Host "Compiling gateway and resolving runtime classpath..."
& mvn -q -DskipTests compile dependency:build-classpath "-Dmdep.outputFile=target\cp.txt" "-Dmdep.includeScope=runtime"
if ($LASTEXITCODE -ne 0) {
    throw "Maven build failed with exit code $LASTEXITCODE"
}

$cpFile = Join-Path $appDir 'target\cp.txt'
$cpText = [System.IO.File]::ReadAllText($cpFile, [System.Text.Encoding]::UTF8).Trim()
$classpath = (Join-Path $appDir 'target\classes') + ';' + $cpText

if ($Profile) {
    $env:SPRING_PROFILES_ACTIVE = $Profile
    Write-Host "Starting learning-gateway with profile '$Profile' on http://localhost:8088 ..."
} else {
    Write-Host "Starting learning-gateway on http://localhost:8088 ..."
}

& java -cp $classpath com.example.gateway.GatewayApplication
exit $LASTEXITCODE

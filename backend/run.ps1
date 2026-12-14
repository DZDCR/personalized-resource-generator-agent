param(
    [string]$Profile = ""
)

$ErrorActionPreference = 'Stop'
$appDir = (Get-Location).Path
Set-Location $appDir

# ---------------------------------------------------------------------------
# 项目固定使用 JDK 21。
# 本机默认 JAVA_HOME 常常指向更新的 JDK（如 24），而 Lombok 1.18.34 只支持到 21，
# 在 22+ 上注解处理阶段会直接崩掉、堆栈里看不出根因。所以启动脚本自己挑 JDK 21：
# 命中就用，命中不了给一句能照做的提示，而不是把异常抛给使用者。
# ---------------------------------------------------------------------------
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
    Write-Host ""
    Write-Host "[ERROR] 找不到 JDK 21，本项目必须用 JDK 21 构建和运行。" -ForegroundColor Red
    Write-Host "        当前 JAVA_HOME = $($env:JAVA_HOME)"
    Write-Host "        已检查 JDK 24 等其它版本：Lombok 1.18.34 在 JDK 22+ 上无法工作。"
    Write-Host "        安装 JDK 21 后重试，或临时指定："
    Write-Host '          $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot"'
    Write-Host ""
    exit 1
}

$env:JAVA_HOME = $jdk21
$env:PATH = (Join-Path $jdk21 'bin') + ';' + $env:PATH
Write-Host "Using JDK 21: $jdk21"

if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) {
    Write-Host ""
    Write-Host "[ERROR] 找不到 mvn 命令，请先安装 Maven 3.9+ 并加入 PATH。" -ForegroundColor Red
    Write-Host ""
    exit 1
}

Write-Host "Compiling backend and resolving runtime classpath..."
& mvn -q -DskipTests compile dependency:build-classpath "-Dmdep.outputFile=target\cp.txt" "-Dmdep.includeScope=runtime"
if ($LASTEXITCODE -ne 0) {
    throw "Maven build failed with exit code $LASTEXITCODE"
}

$cpFile = Join-Path $appDir 'target\cp.txt'
$cpText = [System.IO.File]::ReadAllText($cpFile, [System.Text.Encoding]::UTF8).Trim()
$classpath = (Join-Path $appDir 'target\classes') + ';' + $cpText

if ($Profile) {
    $env:SPRING_PROFILES_ACTIVE = $Profile
    Write-Host "Starting learning-agent-system with profile '$Profile' on http://localhost:8080 ..."
} else {
    Write-Host "Starting learning-agent-system on http://localhost:8080 ..."
}

& java -cp $classpath com.example.learning.LearningApplication
exit $LASTEXITCODE

param(
    # Accepts both -Ports 5432,6379 (parsed as array) and -Ports "5432,6379".
    # Declaring it as [string] would turn an incoming array into "System.Object[]"
    # and every port would be dropped.
    [object]$Ports = @(5432, 6379, 9000, 1080),
    [int]$TimeoutSeconds = 90
)

# Deliberately ASCII-only: Windows PowerShell 5.1 decodes BOM-less UTF-8 files
# with the ANSI code page. Non-ASCII comments get mangled and can break even the
# surrounding syntax (observed: "string is missing the terminator").
$ErrorActionPreference = 'SilentlyContinue'
$ProgressPreference = 'SilentlyContinue'

# TcpClient instead of Test-NetConnection: the latter draws a progress bar that
# floods the console and is an order of magnitude slower per probe.
function Test-TcpPort {
    param([int]$Port, [int]$TimeoutMs = 800)
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $task = $client.ConnectAsync('127.0.0.1', $Port)
        if (-not $task.Wait($TimeoutMs)) {
            return $false
        }
        return $client.Connected
    }
    catch {
        return $false
    }
    finally {
        $client.Dispose()
    }
}

if ($Ports -is [array]) {
    $portList = @($Ports | ForEach-Object { [int]$_ })
}
else {
    $portList = @(
        ($Ports -split ',') |
            Where-Object { $_ -match '^\s*\d+\s*$' } |
            ForEach-Object { [int]$_.Trim() }
    )
}

if (-not $portList -or $portList.Count -eq 0) {
    Write-Host "      [WARN] no valid port parsed, skip waiting"
    exit 0
}

foreach ($port in $portList) {
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $ready = $false

    while ((Get-Date) -lt $deadline) {
        if (Test-TcpPort -Port $port) {
            $ready = $true
            break
        }
        Start-Sleep -Milliseconds 500
    }

    if ($ready) {
        Write-Host "      port $port ready"
    }
    else {
        Write-Host "      [WARN] port $port not ready within $TimeoutSeconds s"
    }
}

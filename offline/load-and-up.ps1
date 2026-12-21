param(
    [switch]$NoBrowser
)

$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

$tar = Join-Path $PSScriptRoot 'learning-system-images.tar'
$shaFile = Join-Path $PSScriptRoot 'learning-system-images.tar.sha256'
$compose = Join-Path $PSScriptRoot 'docker-compose.offline.yml'
$envFile = Join-Path $PSScriptRoot '.env.offline'
$envExample = Join-Path $PSScriptRoot '.env.offline.example'

if (-not (Test-Path -LiteralPath $tar)) {
    throw "Missing $tar. Put the offline image tar in the offline folder first."
}
if (-not (Test-Path -LiteralPath $compose)) {
    throw "Missing $compose."
}

Write-Host '[1/5] Checking Docker...'
docker version --format '{{.Server.Version}}' | Out-Null
if ($LASTEXITCODE -ne 0) {
    throw 'Docker daemon is not available. Start Docker Desktop first.'
}

Write-Host '[2/5] Verifying image tar checksum...'
if (Test-Path -LiteralPath $shaFile) {
    $expected = ((Get-Content -LiteralPath $shaFile -Raw).Trim() -split '\s+')[0].ToUpperInvariant()
    $actual = (Get-FileHash -LiteralPath $tar -Algorithm SHA256).Hash.ToUpperInvariant()
    if ($expected -ne $actual) {
        throw "SHA256 mismatch: expected $expected, got $actual."
    }
    Write-Host "      SHA256 OK: $actual"
} else {
    Write-Warning "No checksum file found: $shaFile"
}

Write-Host '[3/5] Loading images...'
docker load -i $tar
if ($LASTEXITCODE -ne 0) {
    throw 'docker load failed.'
}

if (-not (Test-Path -LiteralPath $envFile)) {
    Copy-Item -LiteralPath $envExample -Destination $envFile
    Write-Warning 'Created .env.offline from .env.offline.example.'
}

$apiKey = $env:OPENAI_API_KEY
if ([string]::IsNullOrWhiteSpace($apiKey)) {
    $envText = Get-Content -LiteralPath $envFile -Raw
    if ($envText -match '(?m)^OPENAI_API_KEY=(.*)$') {
        $apiKey = $Matches[1].Trim()
    }
}
if ([string]::IsNullOrWhiteSpace($apiKey)) {
    throw 'OPENAI_API_KEY is required: set it in .env.offline (or the OS environment) and run this script again. The Spring AI bean validates it during startup.'
}

$managedNames = @(
    'learning-mysql', 'learning-redis', 'learning-rabbitmq', 'learning-kafka', 'learning-neo4j',
    'learning-qdrant', 'learning-elasticsearch', 'learning-rustfs', 'learning-rustfs-perms', 'learning-tusd',
    'learning-backend', 'learning-backend-2', 'learning-gateway', 'learning-frontend'
)
$existing = docker ps -a --format '{{.Names}}' | Where-Object { $managedNames -contains $_ }
if ($existing) {
    throw 'Existing learning stack containers found. Stop/remove the old compose stack first, or run the offline package on a clean machine.'
}

Write-Host '[4/5] Starting the offline stack...'
docker compose -f $compose --env-file $envFile up -d --no-build
if ($LASTEXITCODE -ne 0) {
    throw 'docker compose up failed.'
}

Write-Host '[5/5] Waiting for http://127.0.0.1/api/ops/health ...'
$ready = $false
for ($i = 0; $i -lt 90; $i++) {
    try {
        $response = Invoke-WebRequest -Uri 'http://127.0.0.1/api/ops/health' -UseBasicParsing -TimeoutSec 5
        if ($response.StatusCode -eq 200) {
            $ready = $true
            break
        }
    } catch {
    }
    Start-Sleep -Seconds 2
}
if (-not $ready) {
    throw 'Health check timeout. Run: docker compose -f docker-compose.offline.yml ps'
}

Write-Host ''
Write-Host 'Deployment is ready: http://localhost'
Write-Host 'Admin demo login: admin / Admin@12345'
Write-Host 'Stop: docker compose -f docker-compose.offline.yml down'
if (-not $NoBrowser) {
    Start-Process 'http://localhost'
}

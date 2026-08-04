# Loads .env into the environment and starts the POC backend.
#
# Spring Boot does not read .env files on its own, and this POC deliberately adds no dependency the
# main BloomSocial backend does not already have — so the loading happens here instead.
#
#   .\run.ps1

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

# A backend left running from a previous session is the usual reason a rebuild fails: Maven cannot
# overwrite target/classes while a JVM holds it, and the new instance cannot bind the port.
$port = if ($env:SERVER_PORT) { [int]$env:SERVER_PORT } else { 8081 }
$busy = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue
if ($busy) {
    $owner = Get-Process -Id $busy[0].OwningProcess -ErrorAction SilentlyContinue
    Write-Host "Port $port is already in use by PID $($busy[0].OwningProcess) ($($owner.ProcessName))." -ForegroundColor Yellow
    Write-Host "Stop it first:  Stop-Process -Id $($busy[0].OwningProcess) -Force" -ForegroundColor Yellow
    exit 1
}

if (Test-Path .env) {
    Get-Content .env | ForEach-Object {
        $line = $_.Trim()
        if ($line -eq '' -or $line.StartsWith('#')) { return }
        $split = $line.IndexOf('=')
        if ($split -lt 1) { return }
        $name = $line.Substring(0, $split).Trim()
        # Strip surrounding quotes; a secret pasted with quotes would otherwise be sent verbatim.
        $value = $line.Substring($split + 1).Trim().Trim('"').Trim("'")
        Set-Item -Path "env:$name" -Value $value
    }
    Write-Host "Loaded .env" -ForegroundColor Green
} else {
    Write-Host "No .env found — copy .env.example to .env and add your Pinterest credentials." -ForegroundColor Yellow
}

if (-not $env:PINTEREST_CLIENT_ID -or -not $env:PINTEREST_CLIENT_SECRET) {
    # Not fatal: the app starts unconfigured on purpose so the UI can say so rather than fail to load.
    Write-Host "PINTEREST_CLIENT_ID / PINTEREST_CLIENT_SECRET are not set — the connect flow will return 503." -ForegroundColor Yellow
}

mvn spring-boot:run

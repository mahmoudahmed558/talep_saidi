<#
.SYNOPSIS
  Starts the full Taleb Saidi local development stack (PostgreSQL 18 + Spring Boot API + React Vite Frontend)
  with zero Docker or system-password friction.

.EXAMPLE
  .\run-local.ps1              # Starts isolated PG18 on port 5433 + Backend (:8080) + Frontend (:5173)
  .\run-local.ps1 -DebugMode   # Same, with JDWP remote debug port 5005 enabled for IntelliJ / VS Code
  .\run-local.ps1 -ResetDb     # Wipes local demo DB and re-seeds fresh demo data from scratch
  .\run-local.ps1 -StopDb      # Stops the isolated local PostgreSQL 18 cluster cleanly
#>
param(
    [switch]$DebugMode,
    [switch]$ResetDb,
    [switch]$StopDb,
    [int]$PgPort = 5433
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$PgBin = "C:\Program Files\PostgreSQL\18\bin"
$LocalDevDir = Join-Path $RepoRoot ".local-dev"
$PgDataDir = Join-Path $LocalDevDir "pg18-data"
$PgLogFile = Join-Path $LocalDevDir "pg18.log"

if (-not (Test-Path (Join-Path $PgBin "pg_ctl.exe"))) {
    Write-Error "PostgreSQL 18 binaries not found at $PgBin. Install PostgreSQL 18 or use 'docker compose up -d'."
    exit 1
}

if ($StopDb) {
    if (Test-Path $PgDataDir) {
        & "$PgBin\pg_ctl.exe" -D $PgDataDir stop -m fast 2>$null
        Write-Host "Stopped local PostgreSQL 18 cluster." -ForegroundColor Yellow
    }
    exit 0
}

if ($ResetDb -and (Test-Path $PgDataDir)) {
    Write-Host "Resetting local demo database..." -ForegroundColor Yellow
    & "$PgBin\pg_ctl.exe" -D $PgDataDir stop -m immediate 2>$null
    Start-Sleep -Seconds 1
    Remove-Item -Recurse -Force $PgDataDir
}

New-Item -ItemType Directory -Force -Path $LocalDevDir | Out-Null

# 1. Initialize isolated local PostgreSQL 18 cluster if not yet created
if (-not (Test-Path (Join-Path $PgDataDir "PG_VERSION"))) {
    Write-Host "[1/3] Initializing isolated PostgreSQL 18 cluster in .local-dev\pg18-data (port $PgPort)..." -ForegroundColor Cyan
    $pwFile = Join-Path $LocalDevDir "pgpass.tmp"
    [System.IO.File]::WriteAllText($pwFile, "postgres", [System.Text.UTF8Encoding]::new($false))
    try {
        & "$PgBin\initdb.exe" -D $PgDataDir -U postgres --pwfile="$pwFile" -E UTF8 --no-locale | Out-Null
    } finally {
        Remove-Item -Force -ErrorAction SilentlyContinue $pwFile
    }
}

# 2. Start PostgreSQL 18 if not already running (use pg_isready loop so PowerShell never blocks on inherited stdout handles)
& "$PgBin\pg_isready.exe" -h 127.0.0.1 -p $PgPort -U postgres 2>$null | Out-Null
if ($LASTEXITCODE -ne 0) {
    Write-Host "[1/3] Starting local PostgreSQL 18 on localhost:$PgPort..." -ForegroundColor Cyan
    Start-Process -FilePath "$PgBin\pg_ctl.exe" -ArgumentList @("-D", "`"$PgDataDir`"", "-l", "`"$PgLogFile`"", "-o", "`"-p $PgPort -k $LocalDevDir`"", "start") -WindowStyle Hidden
    $pgReady = $false
    for ($i = 0; $i -lt 20; $i++) {
        Start-Sleep -Milliseconds 500
        & "$PgBin\pg_isready.exe" -h 127.0.0.1 -p $PgPort -U postgres 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $pgReady = $true; break }
    }
    if (-not $pgReady) {
        Write-Error "Local PostgreSQL 18 failed to become ready on port $PgPort. Check $PgLogFile"
        exit 1
    }
    Write-Host "[1/3] Local PostgreSQL 18 is ready on localhost:$PgPort." -ForegroundColor Green
} else {
    Write-Host "[1/3] Local PostgreSQL 18 is already running on localhost:$PgPort." -ForegroundColor Green
}

# Ensure taleb_saidi database exists
$env:PGPASSWORD = "postgres"
$dbExists = & "$PgBin\psql.exe" -h 127.0.0.1 -p $PgPort -U postgres -tAc "SELECT 1 FROM pg_database WHERE datname='taleb_saidi'" 2>$null
if ($dbExists -ne "1") {
    Write-Host "      Creating database 'taleb_saidi'..." -ForegroundColor Cyan
    & "$PgBin\psql.exe" -h 127.0.0.1 -p $PgPort -U postgres -c "CREATE DATABASE taleb_saidi;" | Out-Null
}

# 3. Launch Frontend (Vite :5173) in a dedicated PowerShell window
Write-Host "[2/3] Launching Frontend (React 19 + Vite) on http://localhost:5173 ..." -ForegroundColor Cyan
$feDir = Join-Path $RepoRoot "frontend"
Start-Process powershell -ArgumentList "-NoExit", "-Command", "Set-Location '$feDir'; npm run dev"

# 4. Launch Backend (Spring Boot :8080) in current terminal with local demo seeder enabled
Write-Host "[3/3] Launching Backend (Spring Boot) on http://localhost:8080 (Profile: local)..." -ForegroundColor Cyan
$env:SPRING_PROFILES_ACTIVE = "local"
$env:DB_HOST = "127.0.0.1"
$env:DB_PORT = "$PgPort"
$env:DB_NAME = "taleb_saidi"
$env:DB_USER = "postgres"
$env:DB_PASSWORD = "postgres"
$env:DEV_SEED_ENABLED = "true"
$env:REFRESH_COOKIE_SECURE = "false"

Set-Location $RepoRoot
if ($DebugMode) {
    Write-Host "      JDWP Debugger enabled on localhost:5005 (attach IntelliJ / VS Code Remote JVM Debug)" -ForegroundColor Magenta
    .\mvnw.cmd spring-boot:run "-Dspring-boot.run.jvmArguments=-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005"
} else {
    .\mvnw.cmd spring-boot:run
}

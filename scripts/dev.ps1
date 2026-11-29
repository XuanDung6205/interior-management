<#
.SYNOPSIS
    One-command local development startup for Nếp Nhà (MariaDB + Redis + Migrate + Seed + Frontend + Backend).
.DESCRIPTION
    1. Loads .env (creates it from .env.example if missing and prompts you to fill passwords).
    2. Starts MariaDB 12.2 and Redis 7 via Docker Compose.
    3. Runs idempotent V001-V015 migrations and unified demo seed (90 products / 270 SKUs, banners, articles, coupons, demo accounts).
    4. Installs frontend dependencies if needed and starts Vite (http://127.0.0.1:5173) + Spring Boot (http://127.0.0.1:8080).
#>
param(
    [switch]$SkipSeed,
    [switch]$ResetDb
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$EnvFile = Join-Path $Root '.env'
$ExampleFile = Join-Path $Root '.env.example'

if (-not (Test-Path $EnvFile)) {
    Copy-Item $ExampleFile $EnvFile
    Write-Host "Đã tạo file .env từ .env.example." -ForegroundColor Yellow
    Write-Host "Vui lòng mở .env, điền DB_PASSWORD và DEMO_PASSWORD (tối thiểu 10 ký tự), rồi chạy lại .\scripts\dev.ps1" -ForegroundColor Yellow
    exit 1
}

# Load .env into current process environment
Get-Content $EnvFile | ForEach-Object {
    if ($_ -match '^\s*([^#][^=]+?)\s*=\s*(.*)$') {
        $key = $matches[1].Trim()
        $val = $matches[2].Trim()
        [Environment]::SetEnvironmentVariable($key, $val, 'Process')
    }
}

if (-not $env:DB_PASSWORD) {
    Write-Error "Thiếu DB_PASSWORD trong file .env."
}
if (-not $SkipSeed -and (-not $env:DEMO_PASSWORD -or $env:DEMO_PASSWORD.Length -lt 10)) {
    Write-Error "Thiếu DEMO_PASSWORD (tối thiểu 10 ký tự) trong file .env."
}
if (-not $env:DB_NAME) { $env:DB_NAME = 'furniture_shop_dev' }
if (-not $env:DB_URL) { $env:DB_URL = "jdbc:mariadb://127.0.0.1:3306/$($env:DB_NAME)" }

Set-Location $Root

if ($ResetDb) {
    Write-Host "[1/4] Reset database volume sạch để đồng bộ lại từ đầu..." -ForegroundColor Yellow
    docker compose down -v
}

Write-Host "[1/4] Khởi động MariaDB & Redis trong Docker..." -ForegroundColor Cyan
docker compose up -d mariadb redis

$initAction = if ($SkipSeed) { 'migrate' } else { 'init' }
Write-Host "[2/4] Tự động chạy migration (V001-V016) và nạp dữ liệu đồng bộ ($initAction)..." -ForegroundColor Cyan
docker compose run --rm db-init $initAction

$FrontendDir = Join-Path $Root 'frontend'
if (-not (Test-Path (Join-Path $FrontendDir 'node_modules'))) {
    Write-Host "[3/4] Cài đặt dependencies frontend (lần đầu)..." -ForegroundColor Cyan
    Push-Location $FrontendDir
    npm ci
    Pop-Location
}

Write-Host "[3/4] Mở Frontend Vite tại http://127.0.0.1:5173 ..." -ForegroundColor Green
Start-Process powershell -ArgumentList '-NoExit', '-Command', "Set-Location '$FrontendDir'; npm run dev"

Write-Host "[4/4] Khởi động Backend Spring Boot tại http://127.0.0.1:8080 ..." -ForegroundColor Green
Write-Host "      Tài khoản demo: admin / staff / customer (mật khẩu là DEMO_PASSWORD trong .env)" -ForegroundColor DarkGray
& (Join-Path $Root 'mvnw.cmd') spring-boot:run

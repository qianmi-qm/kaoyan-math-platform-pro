# Build + package + upload, run on your Windows PC.
# Usage:
#   .\deploy\build-local.ps1 -ServerIp 43.x.x.x
#   .\deploy\build-local.ps1 -ServerIp 43.x.x.x -Tag 1.0.1 -SshUser ubuntu
# Note: the 2C2G server cannot build images (Maven/npm would OOM MySQL),
# so images are always built here and copied over.
# (This file is intentionally ASCII-only: Windows PowerShell 5.1 misreads
#  UTF-8 .ps1 files without BOM.)
param(
    [Parameter(Mandatory = $true)][string]$ServerIp,
    [string]$Tag = "1.0.0",
    [string]$SshUser = "root"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$buildDir = Join-Path $root "deploy\build"
New-Item -ItemType Directory -Force -Path $buildDir | Out-Null

Write-Host "[1/4] Building images (backend + frontend)..." -ForegroundColor Cyan
docker compose build backend frontend
if ($LASTEXITCODE -ne 0) { throw "image build failed" }

$backendId = (docker compose images -q backend).Trim()
$frontendId = (docker compose images -q frontend).Trim()
if (-not $backendId -or -not $frontendId) { throw "cannot resolve image id, check docker compose build output" }

docker tag $backendId "kaoyan-backend:$Tag"
docker tag $frontendId "kaoyan-frontend:$Tag"
Write-Host "    tagged: kaoyan-backend:$Tag / kaoyan-frontend:$Tag"

Write-Host "[2/4] Saving images to deploy\build ..." -ForegroundColor Cyan
docker save -o "$buildDir\backend.tar" "kaoyan-backend:$Tag"
docker save -o "$buildDir\frontend.tar" "kaoyan-frontend:$Tag"

Write-Host "[3/4] Packing source (no deps, no build output)..." -ForegroundColor Cyan
$appTar = "$buildDir\app.tar.gz"
if (Test-Path $appTar) { Remove-Item $appTar -Force }
tar -czf $appTar `
    --exclude=.git `
    --exclude=node_modules `
    --exclude=target `
    --exclude=dist `
    --exclude=build `
    --exclude=backups `
    --exclude=playwright-report `
    --exclude=test-results `
    .
if ($LASTEXITCODE -ne 0) { throw "source packing failed" }

Write-Host "[4/4] Uploading to ${SshUser}@${ServerIp} ..." -ForegroundColor Cyan
ssh "${SshUser}@${ServerIp}" 'sudo mkdir -p /opt/kaoyan/incoming && sudo chown -R $USER /opt/kaoyan'
if ($LASTEXITCODE -ne 0) { throw "ssh failed: check server state, port 22, password/key" }

scp "$appTar" "${SshUser}@${ServerIp}:/opt/kaoyan/incoming/"
scp "$buildDir\backend.tar" "${SshUser}@${ServerIp}:/opt/kaoyan/incoming/"
scp "$buildDir\frontend.tar" "${SshUser}@${ServerIp}:/opt/kaoyan/incoming/"

Write-Host ""
Write-Host "Upload done. Next, on the server:" -ForegroundColor Green
Write-Host "  cd /opt/kaoyan"
Write-Host "  tar -xzf incoming/app.tar.gz -C /opt/kaoyan"
Write-Host "  sudo bash deploy/01-init.sh        # first time only"
Write-Host "  bash deploy/02-deploy.sh"

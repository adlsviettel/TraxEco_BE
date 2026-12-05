<#
.SYNOPSIS
    Builds ONLY a single TraxEco backend module and hot-restarts ONLY its service/process,
    leaving all other 9 applications running with ZERO downtime!
.EXAMPLE
    .\scripts\deploy-app.ps1 fgs
    .\scripts\deploy-app.ps1 fabric
    .\scripts\deploy-app.ps1 clinic
#>
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [string]$App,

    [switch]$WithCommon,
    [switch]$BuildOnly
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\service-registry.ps1"

$svc = Resolve-TraxEcoService -Name $App
if (-not $svc) {
    Write-Host "Unknown app '$App'. Valid values:" -ForegroundColor Red
    $Script:TraxEcoServices | ForEach-Object {
        Write-Host ("  {0,-10} -> {1} (Port {2})" -f $_.Key, $_.Module, $_.Port) -ForegroundColor Yellow
    }
    exit 1
}

$totalTimer = [System.Diagnostics.Stopwatch]::StartNew()
Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host " HOT-DEPLOYING MODULE: $($svc.Module) (Port $($svc.Port) | $($svc.ServiceName))" -ForegroundColor Cyan
Write-Host " Other 9 services remain 100% online with ZERO downtime!" -ForegroundColor Green
Write-Host "=================================================================" -ForegroundColor Cyan

Push-Location $Script:TraxEcoRoot
try {
    $m2CommonJar = Join-Path $env:USERPROFILE ".m2\repository\com\trax\traxeco-common\0.0.1-SNAPSHOT\traxeco-common-0.0.1-SNAPSHOT.jar"
    if ($WithCommon -or -not (Test-Path $m2CommonJar)) {
        Write-Host "[1/3] Installing parent + traxeco-common and compiling $($svc.Module)..." -ForegroundColor Cyan
        & $Script:MavenCmd install -N -q
        & $Script:MavenCmd install -pl "traxeco-common,$($svc.Module)" -DskipTests -q
    } else {
        Write-Host "[1/3] Compiling ONLY $($svc.Module)..." -ForegroundColor Cyan
        & $Script:MavenCmd package -pl "$($svc.Module)" -DskipTests -q
    }
    if ($LASTEXITCODE -ne 0) {
        throw "Maven build failed for $($svc.Module)!"
    }
} finally {
    Pop-Location
}

$builtJar = Join-Path $Script:TraxEcoRoot "$($svc.Module)\target\$($svc.JarName)"
if (-not (Test-Path $builtJar)) {
    throw "Built JAR not found at $builtJar"
}

if (-not (Test-Path $Script:DistDir)) {
    New-Item -ItemType Directory -Force -Path $Script:DistDir | Out-Null
}

if ($BuildOnly) {
    Copy-Item -Path $builtJar -Destination (Join-Path $Script:DistDir $svc.JarName) -Force
    Write-Host "Build complete (copied to dist-services\$($svc.JarName))." -ForegroundColor Green
    exit 0
}

$restartTimer = [System.Diagnostics.Stopwatch]::StartNew()
Write-Host "[2/3] Stopping ONLY $($svc.Module) (Port $($svc.Port)) and updating JAR..." -ForegroundColor Yellow
Stop-ServiceOrPortProcess -Svc $svc
Copy-Item -Path $builtJar -Destination (Join-Path $Script:DistDir $svc.JarName) -Force

Write-Host "[3/3] Starting $($svc.Module) on Port $($svc.Port)..." -ForegroundColor Cyan
Start-ServiceOrLocalProcess -Svc $svc

Write-Host "  -> Waiting for Port $($svc.Port) to accept connections..." -NoNewline
while (-not (Test-PortListening -Port $svc.Port) -and $restartTimer.Elapsed.TotalSeconds -lt 35) {
    Start-Sleep -Milliseconds 250
    Write-Host "." -NoNewline
}
Write-Host ""

$restartTimer.Stop()
$totalTimer.Stop()

if (Test-PortListening -Port $svc.Port) {
    $newPid = Get-PortProcessId -Port $svc.Port
    Write-Host "=================================================================" -ForegroundColor Green
    Write-Host (" SUCCESS! [{0}] is UP on port {1} (PID: {2})" -f $svc.Module, $svc.Port, $newPid) -ForegroundColor Green
    Write-Host (" Service Restart Window : {0:N1}s (Gateway auto-buffers requests up to 4s)" -f $restartTimer.Elapsed.TotalSeconds) -ForegroundColor Green
    Write-Host (" Total Build + Deploy   : {0:N1}s" -f $totalTimer.Elapsed.TotalSeconds) -ForegroundColor Green
    Write-Host "=================================================================" -ForegroundColor Green
} else {
    Write-Host "ERROR: Port $($svc.Port) did not come up within 35s. Check logs\$($svc.Module).err.log" -ForegroundColor Red
    exit 1
}

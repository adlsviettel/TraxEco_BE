<#
.SYNOPSIS
    Stops all 10 modular backend services (Ports 8200..8209), or stops a single service if specified.
.EXAMPLE
    .\scripts\stop-all-local.ps1
    .\scripts\stop-all-local.ps1 fgs
#>
param(
    [Parameter(Mandatory = $false, Position = 0)]
    [string]$App = ""
)

$ErrorActionPreference = "Continue"
. "$PSScriptRoot\service-registry.ps1"

if ($App) {
    $svc = Resolve-TraxEcoService -Name $App
    if (-not $svc) {
        Write-Host "Unknown app '$App'." -ForegroundColor Red
        exit 1
    }
    Stop-ServiceOrPortProcess -Svc $svc
    Write-Host "Stopped $($svc.Module) (Port $($svc.Port))." -ForegroundColor Green
    exit 0
}

Write-Host "Stopping all 10 TraxEco Modular Backend Services (Ports 8200..8209)..." -ForegroundColor Yellow
foreach ($svc in $Script:TraxEcoServices) {
    Stop-ServiceOrPortProcess -Svc $svc
}
Write-Host "All modular backend services stopped." -ForegroundColor Green

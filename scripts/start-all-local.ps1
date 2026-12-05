<#
.SYNOPSIS
    Starts all 10 modular backend services (Ports 8200..8209) or starts any that are not yet running.
#>
$ErrorActionPreference = "Stop"
. "$PSScriptRoot\service-registry.ps1"

Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host " Starting All 10 TraxEco Modular Backend Services (Ports 8200-8209)" -ForegroundColor Cyan
Write-Host "=================================================================" -ForegroundColor Cyan

foreach ($svc in $Script:TraxEcoServices) {
    if (Test-PortListening -Port $svc.Port) {
        $existingPid = Get-PortProcessId -Port $svc.Port
        Write-Host ("  [SKIP] {0,-24} already listening on port {1} (PID {2})" -f $svc.Module, $svc.Port, $existingPid) -ForegroundColor Green
    } else {
        Start-ServiceOrLocalProcess -Svc $svc
    }
}

Write-Host ""
Write-Host "Waiting for all 10 ports (8200..8209) to come online..." -ForegroundColor Cyan
$sw = [System.Diagnostics.Stopwatch]::StartNew()
while ($sw.Elapsed.TotalSeconds -lt 45) {
    $upCount = 0
    foreach ($svc in $Script:TraxEcoServices) {
        if (Test-PortListening -Port $svc.Port) {
            $upCount++
        }
    }
    if ($upCount -eq $Script:TraxEcoServices.Count) {
        break
    }
    Start-Sleep -Milliseconds 500
}

& "$PSScriptRoot\status.ps1"

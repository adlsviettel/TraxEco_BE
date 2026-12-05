<#
.SYNOPSIS
    Displays live status of all 10 TraxEco Modular Backend Services (Ports 8200..8209).
#>
. "$PSScriptRoot\service-registry.ps1"

Write-Host ""
Write-Host "=============================================================================================" -ForegroundColor Cyan
Write-Host " TRAXECO MODULAR BACKEND STATUS (Gateway :8200 + 9 Independent Domain Services :8201-:8209)" -ForegroundColor Cyan
Write-Host "=============================================================================================" -ForegroundColor Cyan
Write-Host (" {0,-8} | {1,-24} | {2,-6} | {3,-8} | {4,-8} | {5,-20}" -f "ALIAS", "MODULE", "PORT", "STATUS", "PID", "WINDOWS SERVICE") -ForegroundColor White
Write-Host "---------------------------------------------------------------------------------------------" -ForegroundColor DarkGray

foreach ($svc in $Script:TraxEcoServices) {
    $isUp = Test-PortListening -Port $svc.Port
    $procId = Get-PortProcessId -Port $svc.Port
    $winSvc = Get-Service -Name $svc.ServiceName -ErrorAction SilentlyContinue
    $winStatus = if ($winSvc) { "$($svc.ServiceName) ($($winSvc.Status))" } else { "$($svc.ServiceName) (Local)" }
    $statusText = if ($isUp) { "ONLINE" } else { "OFFLINE" }
    $color = if ($isUp) { "Green" } else { "Red" }
    $pidStr = if ($procId) { "$procId" } else { "-" }

    Write-Host (" {0,-8} | {1,-24} | {2,-6} | {3,-8} | {4,-8} | {5,-20}" -f $svc.Key, $svc.Module, $svc.Port, $statusText, $pidStr, $winStatus) -ForegroundColor $color
}
Write-Host "=============================================================================================" -ForegroundColor Cyan
Write-Host " Tip: To rebuild & hot-restart ONLY 1 app in ~3s without touching other apps, run:" -ForegroundColor Yellow
Write-Host "   .\scripts\deploy-app.ps1 fgs      (or fabric, qcfb, clinic, f2s, tcc, it, rd, coo, factory)" -ForegroundColor Yellow
Write-Host ""

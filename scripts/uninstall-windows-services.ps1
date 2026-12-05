<#
.SYNOPSIS
    Stops and removes all 10 TraxEco Modular Backend Windows Services.
    Requires Administrator privileges.
#>
$ErrorActionPreference = "Continue"
. "$PSScriptRoot\service-registry.ps1"

$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
    Write-Host "WARNING: Uninstalling Windows Services requires running PowerShell as Administrator!" -ForegroundColor Red
    exit 1
}

foreach ($svc in $Script:TraxEcoServices) {
    $existing = Get-Service -Name $svc.ServiceName -ErrorAction SilentlyContinue
    if ($existing) {
        Write-Host "Stopping and removing Windows Service [$($svc.ServiceName)]..." -ForegroundColor Yellow
        Stop-Service -Name $svc.ServiceName -Force -ErrorAction SilentlyContinue
        & sc.exe delete $svc.ServiceName | Out-Null
    }
}

Write-Host "All TraxEco Modular Windows Services removed." -ForegroundColor Green

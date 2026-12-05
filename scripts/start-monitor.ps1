param(
    [switch]$NoBrowser
)

$RootDir = Split-Path -Parent $PSScriptRoot
$MonitorScript = Join-Path $RootDir "monitor\server.mjs"
$MonitorPort = 8099

function Test-MonitorPort {
    try {
        $tcp = New-Object System.Net.Sockets.TcpClient
        $async = $tcp.BeginConnect("127.0.0.1", $MonitorPort, $null, $null)
        $wait = $async.AsyncWaitHandle.WaitOne(200, $false)
        if ($wait -and $tcp.Connected) {
            $tcp.Close()
            return $true
        }
        $tcp.Close()
        return $false
    } catch {
        return $false
    }
}

if (-not (Test-MonitorPort)) {
    Write-Host "Starting TraxEco Modular Service Manager on port $MonitorPort..." -ForegroundColor Cyan
    Start-Process -FilePath "node" `
        -ArgumentList "`"$MonitorScript`"" `
        -WorkingDirectory $RootDir `
        -WindowStyle Hidden | Out-Null

    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    while (-not (Test-MonitorPort) -and $sw.ElapsedMilliseconds -lt 5000) {
        Start-Sleep -Milliseconds 150
    }
}

Write-Host "TraxEco Service Manager is LIVE at: http://localhost:$MonitorPort" -ForegroundColor Green

if (-not $NoBrowser) {
    $edge = "C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
    $chrome = "C:\Program Files\Google\Chrome\Application\chrome.exe"
    if (Test-Path $edge) {
        Start-Process -FilePath $edge -ArgumentList "--app=http://localhost:$MonitorPort --window-size=1440,920"
    } elseif (Test-Path $chrome) {
        Start-Process -FilePath $chrome -ArgumentList "--app=http://localhost:$MonitorPort --window-size=1440,920"
    } else {
        Start-Process "http://localhost:$MonitorPort"
    }
}

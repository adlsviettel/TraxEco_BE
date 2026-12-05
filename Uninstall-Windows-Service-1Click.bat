@echo off
title TraxEco - 1-Click Go Bo Windows Services
cd /d "%~dp0"

reg query "HKU\S-1-5-19" >nul 2>&1
if %errorlevel% neq 0 (
    if /i "%~1"=="ELEVATED" (
        echo [ERROR] Vui long bam chuot phai vao file .bat va chon "Run as administrator"!
        pause
        exit /b 1
    )
    echo [INFO] Dang xin cap quyen Administrator de go bo Windows Services...
    powershell -NoProfile -Command "Start-Process cmd.exe -ArgumentList '/k \"\"%~f0\" ELEVATED\"' -Verb RunAs"
    if %errorlevel% neq 0 (
        echo [ERROR] Vui long bam chuot phai vao file .bat va chon "Run as administrator"!
        pause
    )
    exit /b
)

cd /d "%~dp0"
echo ==============================================================================
echo   DANG DUNG VA GO BO TOAN BO WINDOWS SERVICES TRAXECO...
echo ==============================================================================

for %%S in (
    "TraxEco-Monitor"
    "TraxEco-Gateway"
    "TraxEco-FGS"
    "TraxEco-FabricWH"
    "TraxEco-QCFB"
    "TraxEco-Clinic"
    "TraxEco-F2S"
    "TraxEco-TCC"
    "TraxEco-ITInventory"
    "TraxEco-RDMaterial"
    "TraxEco-COOAccessory"
    "TraxEco-FactoryAPI"
    "TraxEco-Autofgs"
) do (
    echo [-] Dang xoa service %%~S...
    sc.exe stop "%%~S" >nul 2>&1
    sc.exe delete "%%~S" >nul 2>&1
)

taskkill /F /IM TraxEcoServiceHost.exe >nul 2>&1
for %%P in (8099 8200 8201 8202 8203 8204 8205 8206 8207 8208 8209 8210 8093) do (
    for /f "tokens=5" %%A in ('netstat -ano ^| findstr ":%%P " ^| findstr "LISTENING"') do (
        if not "%%A"=="0" taskkill /F /T /PID %%A >nul 2>&1
    )
)

echo.
echo ==============================================================================
echo   HOAN TAT! Da go bo toan bo Windows Services TraxEco khoi services.msc.
echo ==============================================================================
pause
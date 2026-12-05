@echo off
title TraxEco - 1-Click Cai Dat Windows Services [Ports 8099, 8200..8210]
cd /d "%~dp0"

:: Kiem tra quyen Administrator bang HKU\S-1-5-19 [khong phu thuoc LanmanServer]
reg query "HKU\S-1-5-19" >nul 2>&1
if %errorlevel% neq 0 (
    if /i "%~1"=="ELEVATED" (
        echo ==============================================================================
        echo [ERROR] Khong the tu dong lay quyen Administrator!
        echo Vui long copy thu muc nay sang o dia cuc bo [C:\ hoac D:\ tren Server]
        echo sau do bam chuot phai vao file .bat va chon "Run as administrator".
        echo ==============================================================================
        pause
        exit /b 1
    )
    echo [INFO] Dang mo cua so Administrator de cai dat Windows Services...
    powershell -NoProfile -Command "Start-Process cmd.exe -ArgumentList '/k \"\"%~f0\" ELEVATED\"' -Verb RunAs"
    if %errorlevel% neq 0 (
        echo.
        echo [ERROR] Khong the mo cua so Administrator tu dong!
        echo Vui long bam chuot phai vao file Install-Windows-Service-1Click.bat
        echo va chon "Run as administrator".
        pause
    )
    exit /b
)

cd /d "%~dp0"
set "HOST_EXE=%~dp0TraxEcoServiceHost.exe"

if not exist "%HOST_EXE%" (
    echo ==============================================================================
    echo [ERROR] Khong tim thay file TraxEcoServiceHost.exe tai:
    echo   %~dp0
    echo.
    echo Neu ban dang chay file tu o mang [Mapped Drive / Network Share], vui long
    echo copy toan bo thu muc Server-Deploy-Package sang o C:\ hoac D:\ cua Server
    echo roi chay lai file nay!
    echo ==============================================================================
    pause
    exit /b 1
)

echo ==============================================================================
echo   BUOC 1: DUNG CAC TIEN TRINH VA WINDOWS SERVICES CU [NEU DANG CHAY]...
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
    sc.exe stop "%%~S" >nul 2>&1
)

taskkill /F /IM TraxEcoServiceHost.exe >nul 2>&1
for %%P in (8099 8200 8201 8202 8203 8204 8205 8206 8207 8208 8209 8210 8093) do (
    for /f "tokens=5" %%A in ('netstat -ano ^| findstr ":%%P " ^| findstr "LISTENING"') do (
        if not "%%A"=="0" taskkill /F /T /PID %%A >nul 2>&1
    )
)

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
    sc.exe delete "%%~S" >nul 2>&1
)

timeout /t 2 >nul
if exist "%~dp0dist-services\runtime\*.run.jar" del /F /Q "%~dp0dist-services\runtime\*.run.jar" >nul 2>&1

echo.
echo ==============================================================================
echo   BUOC 2: CAI DAT VA KHOI DONG WINDOWS SERVICES MOI TU THU MUC:
echo   %~dp0
echo ==============================================================================

set "MON_JAR=traxeco-monitor-v2.jar"
if not exist "%~dp0%MON_JAR%" set "MON_JAR=traxeco-service-manager.jar"

call :INSTALL_SVC "TraxEco-Monitor"      8099 "%MON_JAR%"                                "256m" "traxeco-monitor"       "TraxEco 00 - Web Service Manager va Live Monitor [Port 8099]"
call :INSTALL_SVC "TraxEco-Gateway"      8200 "dist-services\traxeco-core-gateway.jar"   "512m" "traxeco-core-gateway"  "TraxEco 01 - Core API Gateway va Auth [Port 8200]"
call :INSTALL_SVC "TraxEco-FGS"          8201 "dist-services\traxeco-fgs-wh.jar"         "768m" "traxeco-fgs-wh"        "TraxEco 02 - FGS Smart Warehouse va TotalTV [Port 8201]"
call :INSTALL_SVC "TraxEco-FabricWH"     8202 "dist-services\traxeco-fabric-wh.jar"      "768m" "traxeco-fabric-wh"     "TraxEco 03 - Fabric Warehouse Kho Vai [Port 8202]"
call :INSTALL_SVC "TraxEco-QCFB"         8203 "dist-services\traxeco-qcfb-wh.jar"        "512m" "traxeco-qcfb-wh"       "TraxEco 04 - QCFB 4-Point Inspection [Port 8203]"
call :INSTALL_SVC "TraxEco-Clinic"       8204 "dist-services\traxeco-clinic.jar"         "512m" "traxeco-clinic"        "TraxEco 05 - Clinic Management Phong Y Te [Port 8204]"
call :INSTALL_SVC "TraxEco-F2S"          8205 "dist-services\traxeco-f2s-delivery.jar"   "512m" "traxeco-f2s-delivery"  "TraxEco 06 - F2S Sewing Delivery [Port 8205]"
call :INSTALL_SVC "TraxEco-TCC"          8206 "dist-services\traxeco-tcc.jar"            "512m" "traxeco-tcc"           "TraxEco 07 - TCC Template System [Port 8206]"
call :INSTALL_SVC "TraxEco-ITInventory"  8207 "dist-services\traxeco-it-inventory.jar"   "512m" "traxeco-it-inventory"  "TraxEco 08 - IT Inventory INSW ERP [Port 8207]"
call :INSTALL_SVC "TraxEco-RDMaterial"   8208 "dist-services\traxeco-rd-material.jar"    "512m" "traxeco-rd-material"   "TraxEco 09 - RD Material Library va AI [Port 8208]"
call :INSTALL_SVC "TraxEco-COOAccessory" 8209 "dist-services\traxeco-coo-accessory.jar"  "512m" "traxeco-coo-accessory" "TraxEco 10 - COO, QC Accessory va Accessory WH [Port 8209]"
if exist "dist-services\traxeco-factory-api.jar" (
    call :INSTALL_SVC "TraxEco-FactoryAPI" 8210 "dist-services\traxeco-factory-api.jar" "384m" "traxeco-factory-api"   "TraxEco 11 - adidas Factory API Tech Docs [Port 8210]"
)
if exist "dist-services\traxeco-auto_fgs.jar" (
    call :INSTALL_SVC "TraxEco-Autofgs"  8093 "dist-services\traxeco-auto_fgs.jar"       "512m" "traxeco-auto_fgs"      "TraxEco 12 - Auto Finish Goods [Port 8093]"
)

echo.
echo ==============================================================================
echo   HOAN TAT! Da dang ky va khoi dong Windows Services trong services.msc!
echo   - Trang quan ly va Monitor : http://localhost:8099
echo   - Core API Gateway         : http://localhost:8200
echo ==============================================================================
timeout /t 2 >nul
start "" "http://localhost:8099"
pause
exit /b 0

:INSTALL_SVC
set "SVC_NAME=%~1"
set "SVC_PORT=%~2"
set "SVC_JAR=%~3"
set "SVC_XMX=%~4"
set "SVC_LOG=%~5"
set "SVC_DESC=%~6"

echo [+] Dang cai dat Service: %SVC_NAME% - Port %SVC_PORT%...
sc.exe create "%SVC_NAME%" binPath= "\"%HOST_EXE%\" \"%SVC_NAME%\" %SVC_PORT% \"%SVC_JAR%\" \"%SVC_XMX%\" \"%SVC_LOG%\"" displayname= "%SVC_DESC%" start= auto >nul 2>&1
sc.exe config "%SVC_NAME%" binPath= "\"%HOST_EXE%\" \"%SVC_NAME%\" %SVC_PORT% \"%SVC_JAR%\" \"%SVC_XMX%\" \"%SVC_LOG%\"" displayname= "%SVC_DESC%" start= auto >nul 2>&1
sc.exe description "%SVC_NAME%" "%SVC_DESC%" >nul 2>&1
sc.exe failure "%SVC_NAME%" reset= 86400 actions= restart/3000/restart/3000/restart/3000 >nul 2>&1
sc.exe start "%SVC_NAME%" >nul 2>&1
echo     -^> Da bat %SVC_NAME% thanh cong
goto :eof
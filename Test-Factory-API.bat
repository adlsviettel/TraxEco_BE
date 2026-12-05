@echo off
REM Kiem tra ket noi toi adidas Factory API bang file config\factory-api.properties (khong anh huong service dang chay)
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\test-factory-api.ps1"
echo.
pause

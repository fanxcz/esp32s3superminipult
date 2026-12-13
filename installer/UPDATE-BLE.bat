@echo off
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0Update-BLE.ps1"
set "result=%ERRORLEVEL%"
pause
exit /b %result%

@echo off
setlocal
set "POWERSHELL_TELEMETRY_OPTOUT=1"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0Test-Mouse.ps1"
set "result=%ERRORLEVEL%"
pause
exit /b %result%

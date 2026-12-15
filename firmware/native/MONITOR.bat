@echo off
setlocal
cd /d "%~dp0"
if "%~1"=="" (
  echo Usage: MONITOR.bat COM_UART
  exit /b 1
)
if not defined IDF_PATH exit /b 1
idf.py -p "%~1" monitor
exit /b %errorlevel%

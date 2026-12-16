@echo off
setlocal
cd /d "%~dp0"
where py >nul 2>nul
if errorlevel 1 goto python
py -3 companion\pult_latency.py
goto done
:python
python companion\pult_latency.py
:done
if errorlevel 1 pause

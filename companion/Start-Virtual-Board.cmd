@echo off
cd /d "%~dp0"
echo Use your PC Wi-Fi IPv4 address on a trusted network.
ipconfig
set "addr="
set /p "addr=IPv4 (Enter for localhost): "
if not defined addr set "addr=127.0.0.1"
where py >nul 2>nul
if errorlevel 1 (
  python virtual_board.py --bind "%addr%"
) else (
  py -3 virtual_board.py --bind "%addr%"
)
pause

param([string]$Layout='')
Write-Host 'Back up your files and safely eject PULT before proceeding.'
$ErrorActionPreference = 'Stop'
Write-Host 'Hold BOOT, briefly press RESET (RST), then release BOOT.'
Write-Host 'Without a RESET button, reconnect USB while holding BOOT, then release BOOT.'
[void](Read-Host 'Press Enter after Windows detects the board')
$ports = [System.IO.Ports.SerialPort]::GetPortNames() | Sort-Object
Write-Host "Detected serial ports $($ports -join ', ')"
$port = (Read-Host 'Enter the board COM port').Trim().ToUpperInvariant()
& (Join-Path $PSScriptRoot 'build.ps1') -Mode flash -UploadPort $port -Layout $Layout
exit $LASTEXITCODE

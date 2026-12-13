$ErrorActionPreference = 'Stop'
Set-StrictMode -Version 2
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$root = $PSScriptRoot
$tools = Join-Path $env:LOCALAPPDATA 'EspPult\Tools'
$dist = Join-Path $root 'dist'

function Invoke-Tool {
    param([string]$Bin, [string[]]$Arguments)
    & $Bin @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$(Split-Path -Leaf $Bin) failed with exit code $LASTEXITCODE." }
}

function Get-Archive {
    param([string]$Url, [string]$Output)
    $cache = Join-Path $tools ('download-' + [Guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Force $cache | Out-Null
    try {
        $zip = Join-Path $cache 'download.zip'
        Write-Host "Downloading $Url"
        Invoke-WebRequest -UseBasicParsing -Uri $Url -OutFile $zip
        Expand-Archive -LiteralPath $zip -DestinationPath $Output -Force
    } finally {
        Remove-Item -LiteralPath $cache -Recurse -Force
    }
}


try {
    $data = Join-Path $root 'data'
    $checks = @{
        'table.bin' = 'f5441f03d8a69f1b21d64e207fbded419c5e0b3764aa365398713aa19cc7cd6f'
        'empty.bin' = '7c662362223377b6b73149c18812f2ba41b0f4e3f7460d996af89cb6cd955189'
        'app.bin' = 'f277bf8cb05822accae93b231bc3bdfa5968545d4f6ff5a9d8aefe823651194d'
        'boot.bin' = '9e32220873b34107b3e49cfb9404c4380c7d6a5863cae337f6552bd619343062'

    }
    foreach ($name in $checks.Keys) {
        if ((Get-FileHash -LiteralPath (Join-Path $data $name) -Algorithm SHA256).Hash -ne $checks[$name]) {throw "Damaged file: $name"}
    }
    New-Item -ItemType Directory -Force $tools | Out-Null
    $flashTool = Join-Path $tools 'esptool-5.3.1'
    $cli = Get-ChildItem -LiteralPath $flashTool -Recurse -Filter 'esptool.exe' -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if (-not $cli) {
        Get-Archive 'https://github.com/espressif/esptool/releases/download/v5.3.1/esptool-v5.3.1-windows-amd64.zip' $flashTool
        $cli = Get-ChildItem -LiteralPath $flashTool -Recurse -Filter 'esptool.exe' | Select-Object -First 1
    }
    if (-not $cli) { throw 'esptool.exe is missing after setup.' }

    Write-Host 'ESP32-S3 4MB / PULT 4.1.0 STORAGE / NO BACKUP' -ForegroundColor Yellow
    Write-Host 'This will replace firmware and DELETE ALL FILES on the internal PULT drive.'
    Write-Host 'Close the old installer. Hold BOOT, tap RESET and release BOOT.'
    Write-Host 'No RESET? Reconnect USB while holding BOOT, then release BOOT.'
    $port=(Read-Host 'Type COM3 to install on COM3, another COM number to use it, or Enter to cancel').Trim().ToUpperInvariant()
    if (!$port) {Write-Host 'Cancelled';exit 0}
    if ($port -notmatch '^COM[1-9][0-9]*$') {throw 'Expected COM3 or another COM port.'}
    Invoke-Tool $cli.FullName @('--chip','esp32s3','--port',$port,'--baud','115200',
       '--before','no-reset','--after','hard-reset','write-flash','--compress',
       '0x0',(Join-Path $data 'boot.bin'),'0x8000',(Join-Path $data 'table.bin'),
       '0x10000',(Join-Path $data 'app.bin'),'0x1a0000',(Join-Path $data 'empty.bin'))
    Write-Host 'DONE. Reconnect USB without BOOT. Look for PULT.' -ForegroundColor Green
    exit 0
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Red
    exit 1
}

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
Write-Host 'Use normal USB mode, not BOOT. Close serial monitors.'
Write-Host "Detected ports $([IO.Ports.SerialPort]::GetPortNames() -join ', ')"
$name = (Read-Host 'Enter the running ESP32 COM port').Trim().ToUpperInvariant()
if ($name -notmatch '^COM[1-9][0-9]*$') { throw 'Invalid COM port' }
$serial = [IO.Ports.SerialPort]::new($name,115200)
$serial.DtrEnable = $true
$serial.ReadTimeout = 2500
$serial.WriteTimeout = 1500
function Invoke-PultCommand([string]$command) {
    $serial.DiscardInBuffer()
    $serial.WriteLine($command)
    $reply = $serial.ReadLine().Trim()
    Write-Host "$command -> $reply"
    return $reply
}
try {
    $serial.Open()
    Start-Sleep -Milliseconds 1200
    $info = Invoke-PultCommand 'mouse_diag'
    if ($info -notmatch 'FW=(3\.[23]|4\.0\.[12]|4\.1\.0)') {throw 'Expected a firmware version with PULT disk support'}
    $mode = (Read-Host 'Choose INTERNAL for the built-in disk or SD for the external microSD module').Trim().ToUpperInvariant()
    if ($mode -notin @('INTERNAL','SD')) {throw 'Cancelled'}
    [void](Invoke-PultCommand "DISK $mode")
    Write-Host 'Safely eject the drive, unplug, then reconnect USB without BOOT.'
} finally {
    $serial.Dispose()
}
exit 0

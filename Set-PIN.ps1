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
    if ($info -notmatch 'FW=3\.[0123]') { throw 'Expected Pult firmware 3.x. Check port and firmware.' }
    if ($info -notmatch 'USB=connected HID=ready') { throw 'USB HID is not ready.' }
    $option = Read-Host 'Type PIN to set a code, OFF to disable PIN, RGB ON or RGB OFF for GPIO48'
    if ($option -eq 'PIN') {
        $secret = Read-Host 'New 8 digit PIN (disables Bluetooth)' -AsSecureString
        $code = [System.Net.NetworkCredential]::new('', $secret).Password
        if ($code -notmatch '^[0-9]{8}$') { throw 'Expected 8 digits' }
        $command = "PIN $code"
    } elseif ($option -eq 'OFF') { $command = 'PIN OFF' }
    elseif ($option -in @('RGB ON','RGB OFF')) { $command = $option.ToUpperInvariant() }
    else { throw 'Cancelled' }
    $serial.DiscardInBuffer()
    $serial.WriteLine($command)
    Write-Host ($serial.ReadLine().Trim())
} finally {
    $serial.Dispose()
}
exit 0

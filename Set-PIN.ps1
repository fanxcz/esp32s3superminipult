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
    if ($info -notmatch 'FW=(3\.[0123]|4\.0\.[12]|4\.1\.0)') { throw 'Expected compatible Pult firmware. Check port and firmware.' }
    if ($info -notmatch 'USB=connected HID=ready') { throw 'USB HID is not ready.' }
    $option = Read-Host 'PIN = Wi-Fi PIN, OFF = disable PIN, BLE PAIR = new pairing code, BLE OFF = disable protected BLE, RGB ON/OFF'
    if ($option -eq 'PIN') {
        $secret = Read-Host 'New 8 digit Wi-Fi PIN' -AsSecureString
        $code = [System.Net.NetworkCredential]::new('', $secret).Password
        if ($code -notmatch '^[0-9]{8}$') { throw 'Expected 8 digits' }
        $command = "PIN $code"
    } elseif ($option -eq 'OFF') { $command = 'PIN OFF' }
    elseif ($option -in @('RGB ON','RGB OFF','BLE PAIR','BLE OFF')) { $command = $option.ToUpperInvariant() }
    else { throw 'Cancelled' }
    if ($option -like 'BLE *' -and $info -notmatch 'FW=(4\.0\.2|4\.1\.0)') {throw 'Protected Bluetooth requires firmware 4.0.2 or newer.'}
    $serial.DiscardInBuffer()
    $serial.WriteLine($command)
    Write-Host ($serial.ReadLine().Trim())
} finally {
    $serial.Dispose()
}
exit 0

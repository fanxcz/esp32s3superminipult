$ErrorActionPreference = 'Stop'
$server = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
$server.Start()
try {
    $url = "http://127.0.0.1:$($server.LocalEndpoint.Port)/"
    Write-Host "Open $url in Chrome or Edge. Close this window after flashing."
    Start-Process $url
    while ($true) {
        $client = $server.AcceptTcpClient()
        try {
            $client.ReceiveTimeout = 2500
            $stream = $client.GetStream()
            $reader = [IO.StreamReader]::new($stream)
            $line = $reader.ReadLine()
            if ($line -notmatch '^GET /([a-z0-9_.-]*) HTTP/1\.[01]$') { continue }
            $name = $Matches[1]
            if (!$name) { $name = 'index.html' }
            while ($reader.ReadLine()) {}
            if ($name -notin @('index.html','Pult-Deck-4.0.html','panels.html','android.png','wifi.png','legacy.json','pult.png','app.bin','boot.bin','boot_app0.bin','empty.bin','table.bin')) {
                $reply = [Text.Encoding]::ASCII.GetBytes("HTTP/1.1 404 Not Found`r`nConnection: close`r`n`r`n")
                $stream.Write($reply,0,$reply.Length)
                continue
            }
            $bytes = [IO.File]::ReadAllBytes((Join-Path $PSScriptRoot $name))
            $type = switch ([IO.Path]::GetExtension($name)) {
                '.html' {'text/html; charset=utf-8'}
                '.png' {'image/png'}
                '.json' {'application/json'}
                default {'application/octet-stream'}
            }
            $header = [Text.Encoding]::ASCII.GetBytes("HTTP/1.1 200 OK`r`nContent-Type: $type`r`nContent-Length: $($bytes.Length)`r`nConnection: close`r`n`r`n")
            $stream.Write($header,0,$header.Length)
            $stream.Write($bytes,0,$bytes.Length)
        } catch { Write-Verbose $_ } finally { $client.Close() }
    }
} finally { $server.Stop() }

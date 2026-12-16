# Native 6 performance and memory

Maintainer: [fanxcz](https://github.com/fanxcz). Target: ESP32-S3 SuperMini, 4 MiB Flash, 2 MiB expected quad PSRAM.

## What changed

| Item | Previous native candidate | Performance candidate |
|---|---:|---:|
| Storage factory application slot | 0x220000 / 2.125 MiB | 0x160000 / 1.375 MiB |
| Raw FAT partition (Storage) | 0x1c0000 / 1.75 MiB | 0x280000 / 2.5 MiB |
| SDK USB HID polling request | 5 ms | 1 ms |
| Client timer (Web/Android/Desktop) | 35 ms | 8 ms |
| Pulse | blocking 35 ms | scheduled 12 ms |
| Release maintenance | 20 ms | 2 ms |
| PSRAM | ordinary allocator | explicit volatile file store |
| FAT transfer | open/close per 4 KiB | one open per transfer, bounded worker |

Previous Storage pult_native.bin: **0xda480 = 894080 bytes** in [successful CI](https://github.com/fanxcz/pultesp32s3/actions/runs/49635948460/job/152869538625). New binary size is collected by CI; the application must fit the 0x160000 partition. The raw FAT gain is 768 KiB. FAT metadata, wear levelling, and factory README reduce the available capacity; read fat_free on the actual device. The RAM-disk allocation uses only PSRAM and reserves a small allocator margin; capacity is a live measurement, not guaranteed to be exactly 2 MiB.

## Latency scope

The above polling and timing values are settings, not measured click latency. The firmware now schedules release independently, rejects overlapping pulses explicitly with HTTP 503, and retries neutral reports. Clients retry only explicit busy responses, not ambiguous network failures. Wi-Fi RTT, USB transfer completion and operating-system event delivery still contribute. FatFS flash writes can temporarily stall cache access even with a separate worker.

## Reproducible checks

1. Save a full verified backup, flash the new Storage candidate, open the authenticated local Web UI and read /status.
2. Record detected Flash, PSRAM total, RAM-disk capacity, FAT free bytes, internal heap, mean/peak input handler microseconds and transport errors.
3. With the same phone, host, distance and board, run repeated clicks and diagonal motion; measure input-to-host event time externally (median, p95, max, missed/duplicated actions). Compare to the previous firmware. The internal timer excludes Wi-Fi round-trip and actual host receipt.
4. Upload, download and hash-compare a 1 MiB file and a near-capacity file to each store; verify duplicate rejection, deletion, full-volume rejection, interrupted uploads and simultaneous input. Reboot: Flash data remains; RAM disk must be empty.
5. Exercise keyboard macros, all gamepad axes/buttons, neutral after disconnect, BLE profile, OTA profile, and read-only MSC profile independently. Check USB enumeration on all target operating systems.
6. Verify the backup can be restored. Do not mark the candidate stable until the physical checks pass.

Host tests: N++ protocol compiler and controller tests, RAM store C tests, layout/ZIP/backup checks, Python client regression tests and static timing/UI checks. CI builds each profile separately; no hardware certification is implied.

## Secure Web transport update

The browser now prefers an authenticated binary WebSocket (8-byte command / 2-byte little-endian result). HTTP remains compatible and is used when the socket is not open; an ambiguous command is never replayed. A same-origin authenticated POST issues an expiring single-use HttpOnly cookie. The server verifies Host, Origin and cookie before the upgrade; malformed/oversized frames are rejected. The input limiter permits 250 non-neutral attempts per fixed one-second window; neutral commands remain available. Gzip and a content security policy with exact inline-script/style hashes reduce the UI payload and restrict injected content. There is no TLS on the board: use only its private WPA2 access point; never expose or forward the HTTP port. An authenticated peer can still issue HID commands, so protect both credentials.

The UI displays local handler time and transport round-trip time separately. Neither proves OS receipt. Copying a file between Flash and RAM is explicit, browser-mediated, bounded by 2 MiB and destination capacity, and leaves the source in place; duplicate names are rejected by the endpoints. RAM remains volatile. The keyboard sends standard physical HID usages and an optional one-shot modifier; the host layout determines characters.

## Remaining work and gates

| Items | Current scope |
|---|---|
| 1–2 | Dynamic frequency and coexistence tuning require measured hardware testing. |
| 3 | Binary WebSocket browser path implemented; native clients retain compatible HTTP/BLE. |
| 4–5 | Separate file worker, bounded movement aggregation and asynchronous HID releases; dedicated pinned HID/network tasks still pending. |
| 6 | Handler timing and browser RTT implemented; OS-event timing not yet measured. |
| 7–8 | Gzip, size optimization, independent feature profiles; CI must verify exact firmware size. |
| 9–12 | Bounded buffers, expanded FAT, volatile PSRAM store, explicit disk copies; actual free capacity and endurance require hardware. |
| 13–14 | Physical key grid, modifiers and virtual gamepad; full customizable layout and mapping not yet implemented. |
| 15–18 | Panel editor, offline voice, motion and application profile library remain planned; no microphone permissions requested. |
| 19–24 | Existing N++ SDK plus static ELF budget report; optimizer, runtime profiler, debugger and full IDF replacement remain separate engineering tasks. |
| 25–30 | Studio has a static ELF report and existing build/flash and peripheral preview features; graphical designer, full package manager, live memory monitoring and docs generator remain planned. |

Do not publish this candidate as a stable release before all five build profiles and physical tests pass. No automatic flash erase, remote execution, microphone capture, or unsolicited firmware activation is introduced by this update.

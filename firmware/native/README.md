# Pult 6.0.0-dev.2 — Native firmware

Independent Arduino-free target. N++ owns v6 frame parsing, validation, HID report packing and lease policy. The N++ Embedded SDK supplies TinyUSB, WPA2 AP and low-level C adapters through ESP-IDF 5.5.2. The existing serial companion and FULL/STORAGE variants remain unchanged.

The compiler and SDK are pinned to the same full commit in pult.toml. Set NPP_COMPILER and NPP_SDK_ROOT, activate IDF, run BUILD.bat or idf.py set-target esp32s3 / build. Do not flash an existing board without a verified complete backup. This target uses a different single-app partition layout. It is not a stable release or compatible with the legacy Android WebSocket protocol.

The USB interface is keyboard, mouse and four-axis / 16-button gamepad. Credentials are random per boot, printed on **physical UART** (3.3 V, board-specific wiring); USB-OTG uses the shared internal PHY, so USB Serial/JTAG cannot be assumed available. Connect to the private AP, open http://192.168.4.1/ and enter the UART credentials. Local HTTP only; do not expose it outside the private AP. Native clients use Basic authentication and X-Pult-Client: native-v6 without an Origin header. Browser clients require exact local Origin. No CORS. USB mounting and report behavior need hardware verification.

## Personal Storage build

For a single device without a UART adapter, add `-DPULT_PRIVATE_LOGIN=ON`
to the Storage configuration. The first configure generates `private-login.txt`
inside the build directory. Keep a private copy before cleaning the build.
The same file is reused on rebuilds; the Wi-Fi password and 32-character PIN
survive power cycles. Login is `pult`. The firmware contains these credentials:
keep the build directory and its binaries private. Public builds use the
per-boot UART setup above.

To choose a password, edit the `Wi-Fi: ` line of `private-login.txt` (8–63
printable ASCII characters) and rebuild. Set `-DPULT_WIFI_ONLY=ON` for
private Storage if every device on your WPA2 network should have access to
input and files without a second PIN. The web panel is at `http://192.168.4.1`;
leave the PIN field empty in Android and desktop clients for this mode.

## Windows remote over USB

Storage exposes a vendor HID feature report in addition to the keyboard,
mouse and gamepad. Run `python -m pip install hidapi pyserial` and
`python companion/pult_native.py gui` from the repository root.
The desktop app reads free space and sends controls without joining Wi-Fi.
Storage uses USB CDC for files (303A:4005). Use the Storage tab to list,
upload, download or delete files over the same cable. The attached USB host
has direct access without a PIN. The PC matches the serial number to the HID
device. Transfers use CRC32, 8.3 names and up to 2 MiB per file. Uploads
are staged before rename and never overwrite an existing file. Older 4004
boards support controls only. Use a fresh sdkconfig with the Storage defaults
when upgrading, so that TinyUSB CDC is enabled.

For a standalone Windows executable, install PyInstaller and run
`python -m PyInstaller --onefile --windowed --name Pult-PC --icon companion/art/pult.ico --add-data "companion/art:art" companion/pult_native.py`.

The SuperMini illustration is a stylized model. From the repository root run
`blender -b --factory-startup -P hardware/art/render_pult.py`, resize `dist/art/icons.png`
in Paint to 75% (576 × 384, transparent PNG) as `dist/art/Pult-Paint.png`,
then run `python hardware/art/export_art.py` with Pillow installed.

## Binary protocol 6

POST /input, application/octet-stream, exactly 8 bytes: version=6, opcode, six payload bytes.

| Opcode | Bytes 2..7 |
|---|---|
| 1 mouse | buttons (0..31), signed X, Y, wheel, pan, zero |
| 2 gamepad | signed X,Y,RX,RY, little-endian 16-bit buttons |
| 3 key tap | modifiers, HID usage 4..115, four zero bytes |
| 4 release | all zero |
| 5 click | button mask 1..31, five zero bytes |

Signed axes use two's complement -127..127; 0x80 rejected. Held reports expire after 700 ms and clients must renew active gamepad state. GET /status returns version, protocol, USB readiness, heap and PSRAM stats after authentication. All actions require a ready host. Separate optional OTA, FAT, MSC and BLE profiles are described below; they are not interchangeable. Desktop screen capture is separate from the ESP32 firmware. Host C tests cover malformed packets, authorization, signed axes, dispatch, and expiry; CI builds the ESP32-S3 image.

## Clients

- Web: built into firmware at http://192.168.4.1/.
- Android: the existing app has a V6 development screen with trackpad, sensitivity, dual sticks, 16 buttons and presentation shortcuts. The distinct V6 candidate launches the V6 screen; the legacy recovery screen remains separate.
- Windows / Linux / macOS: run `python companion/pult_native.py gui` (Python with Tk installed), or use `status` and `release` CLI commands. Credentials stay in process memory. The desktop tool is not packaged as an installer yet.

Java, Python and firmware C tests use the same binary vectors. The desktop GUI and Android UI still require end-to-end testing against a flashed board.

## Optional BLE and packaging

Default firmware enables quad PSRAM where detected and uses Wi-Fi/USB HID. Ordinary malloc stays internal; the dedicated RAM disk allocates explicitly from PSRAM, with a small allocator margin. It is not a permanent filesystem. Optional BLE build (separate build directory and sdkconfig):

    idf.py -B build-ble -D SDKCONFIG=sdkconfig.ble -D "SDKCONFIG_DEFAULTS=sdkconfig.defaults;sdkconfig.defaults.ble" -D PULT_ENABLE_BLE=ON set-target esp32s3
    idf.py -B build-ble -D PULT_ENABLE_BLE=ON build

The GATT mailbox accepts the same 8-byte v6 packet after the raw 16-byte token (hex-decode the UART PIN). Encrypted Just Works pairing is not MITM-resistant. A BLE write acknowledgement means the mailbox accepted bytes, not that HID executed them. Use only a private test setting. The Android V6 screen uses Wi-Fi, not this BLE transport yet.

`python native_tool.py package` creates a ZIP of the default build, with hashes and compiler/SDK pins. `FLASH.bat COM3 --confirm` uses the SDK's verified double-read backup and writes only the selected build images. Use the actual ROM download port, which may differ from the physical UART console. `MONITOR.bat COM_UART` uses the separate UART adapter. Backups and build outputs must not be committed.

Diagnostics now return live chip model, revision, core count, detected flash/PSRAM, internal heap, uptime, optional internal temperature and processed-frame counters. Feature flags: 1 mouse, 2 keyboard, 4 gamepad, 8 BLE mailbox, 16 HTTP, 32 PSRAM, 64 temperature. The temperature is the chip's internal sensor, not ambient temperature. Web/Android/desktop clients include a bounded 1–8 key sequence macro editor; these are explicit user-triggered keyboard taps, not scripts or unattended jobs.

## Volatile PSRAM files and latency

The RAM disk is available on every profile if PSRAM allocation succeeds. The embedded UI and /status report its actual capacity and usage (not an assumed 2 MiB). Authenticated GET /ram/files, GET /ram/file?name=NAME.EXT, POST and DELETE /ram/file?name=NAME.EXT use the same ASCII 8.3 rules as FAT, without overwrite. Up to 64 files; deletion compacts the single buffer. A reset loses all files. There is no writable USB RAM disk.

HID presses return once accepted, with a 12 ms independent release timer and 2 ms service interval. Host polling is requested at 1 ms through the pinned N++ SDK. An explicit 503 is retriable; an uncertain network failure must not replay a click. Reported input_mean_us/input_peak_us measure accepted handler work only, not host-visible input latency. See [performance.md](../../docs/performance.md).

## Optional FAT storage profile

The default target does not have a FAT partition. The storage profile adds a distinct 2.5 MiB wear-levelled FAT partition, with a 1.375 MiB factory application slot, on the same 4 MiB chip. It is not compatible with old FULL/STORAGE offsets and must only be provisioned after a verified backup. No automatic formatting takes place at boot. Build a separate factory image with:

    idf.py -B build-storage -D SDKCONFIG=sdkconfig.storage -D "SDKCONFIG_DEFAULTS=sdkconfig.defaults;sdkconfig.defaults.storage" -D PULT_STORAGE_PROFILE=ON set-target esp32s3
    idf.py -B build-storage -D PULT_STORAGE_PROFILE=ON build

Factory FAT image generation includes README.TXT. When the partition mounts, /status reports storage=true and the browser exposes a file manager. Authenticated GET /files and GET /file?name=NAME.EXT list/download; POST and DELETE require the same-origin or native-client check. Files are limited to ASCII 8.3 names, 2 MiB per upload subject to actual free capacity, no overwrite, no subdirectories. A dedicated bounded async worker serializes files while the HTTP server handles HID. FAT uploads stream through one open file and are renamed only after completion. Transfer speed and flash wear require board testing. This is HTTP file storage, not USB mass storage. Do not reuse the factory FAT image in an update that is intended to preserve files. The optional profile has no OTA slots.

CI builds USB, BLE, factory FAT, dual-slot OTA and read-only MSC profiles independently. The packager reads the partition table and refuses to label a FAT factory image as the default profile; its ZIP includes an explicit data-replacement warning. Run the file policy and package tests before distributing these images.

## Separate OTA profile

The 4 MiB OTA profile has two 1.875 MiB application slots and no FAT volume. CI checks whether the firmware fits. POST /ota accepts a raw application image and X-Pult-SHA256 (64 lowercase hex characters, independently verified against a trusted release). Basic authentication and local origin/native client checks are required. Upload verifies the digest and ESP image; POST /ota/activate selects the next boot, without rebooting remotely. POST /ota/abort discards staged state. SHA256 is not a digital signature. No stable automatic rollback or hardware validation is claimed. Never install a different partition layout via OTA.

OTA builds enable ESP-IDF bootloader rollback. After activating a staged image, reboot manually, inspect /status (ota_pending_verify=true), test USB and the network, then POST /ota/confirm with authentication and the native client header. A reset of an unconfirmed pending image causes bootloader rollback when a valid previous slot exists. A second upload is blocked until confirmation/reboot. Factory first-boot recovery still requires a valid fallback image and physical backup. The packager rejects mislabeled OTA/FAT partition tables. This is not a signed OTA implementation; verify the trusted release digest separately.

## OTA clients and screen viewing

Desktop CLI: `python companion/pult_native.py ota-stage --image pult_native.bin --sha256 TRUSTED_SHA256`, then `ota-activate --confirm` only after a successful stage. Restart physically, test controls and network, then use `ota-confirm --confirm`. The client checks the image digest, chip and slot capacity before transmitting. The authenticated web page offers the same separate operations. Android V6 opens the local browser for files/OTA; it does not yet implement native Android OTA transfers. For desktop screen sharing, the existing explicit-consent `companion/screen_share.py` server remains available on the same private network; it exposes a token-protected snapshot as well as MJPEG. The display is served directly from the computer, not transcoded by the ESP32. No background capture or upload is added.

## Read-only USB mass storage profile

The MSC profile exposes an immutable, separately generated raw FAT image (1.75 MiB) via TinyUSB alongside HID. The HTTP file manager does not mount this partition. SCSI writes are rejected and USB reads are checked against partition bounds. Build with `idf.py -B build-msc -D SDKCONFIG=sdkconfig.msc -D "SDKCONFIG_DEFAULTS=sdkconfig.defaults;sdkconfig.defaults.msc" -D NPP_USB_READONLY_MSC=ON set-target esp32s3` and the same options for build. This profile is for factory-supplied documents, not a writable flash drive. It replaces the existing partition map on initial flashing; preserve a verified backup. No host mounting test has yet been performed.

## Release audit

The native CI workflow collects all five profile bundles into a development candidate only after matrix and client tests pass. See [release gate](../../ci/pult6-audit.md). The main-only publication job may publish a prerelease after the required checks and N++ prerequisite succeed; it never creates a stable tag.

Android build 62 opens NativeV6Activity from the launcher, Quick Settings and the widget. Use the signed `Pult-Android.apk` from the controller release. The CI artifact is unsigned. Only the legacy recovery screen uses the bundled Arduino image. Native firmware is distributed separately.

Opcode 6 sends a short USB Consumer Control press on report ID 5. Byte 2 accepts brightness up/down (111/112), next/previous/stop (181/182/183), play/pause (205), mute (226) or volume up/down (233/234). Bytes 3–7 must be zero. Older firmware rejects the command.

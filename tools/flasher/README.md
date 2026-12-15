# Pult Flasher (experimental)

Python 3.11+ is required for the source version. Install dependencies with
`python -m pip install -r tools/flasher/requirements.txt`.

```sh
python tools/flasher/pult_flasher.py list
python tools/flasher/pult_flasher.py --port COM3 inspect
python tools/flasher/pult_flasher.py --port COM3 backup
python tools/flasher/pult_flasher.py --port COM3 flash path/to/firmware.json
python tools/flasher/pult_flasher.py --port COM3 restore path/to/backup.json
```

The Windows CI artifact provides a console executable Pult-Flasher.exe.
Run it with the same arguments. No arguments are guessed when multiple
devices are present. Put the board into download mode if needed.

Flash and restore are destructive operations. The tool checks the chip,
flash capacity, SHA-256 and (for restoration) the original board MAC;
requires explicit confirmation and reads a complete backup before any
write. Never share backups; they may contain credentials and personal files.
Secure boot and flash encryption are not supported by this workflow.
No attempt is made to override esptool security protections.

A firmware manifest describes a trusted merged raw image, e.g.
`{"kind":"firmware","chip":"esp32s3","flash_size":4194304,"offset":0,"image":"portable.ino.merged.bin","sha256":"..."}`.
SHA-256 detects corruption but is not a signature. Only use images from
a trusted build for the exact board and flash capacity. Do not select an
application-only OTA BIN as a merged image. The full S3 storage firmware
still uses the existing layout-preserving USB updater.

Launch the executable without arguments to open an interactive console menu. The build scripts emit firmware.json when Arduino exports a compatible merged image.

## Native 6 multi-image ZIP

`Pult-Flasher.exe --port COM3 flash-native pult-6-native-esp32s3-usb-dev.zip --sha256 TRUSTED_SHA256` (or use Python script). Choose the trusted ZIP checksum from the release. The tool validates image hashes, partition geometry, ESP32-S3/4 MiB identity and offset map, then prompts for FLASH. It reads flash twice and checks the backup before writing. Native profiles replace partition layout; this is not a data-preserving update. Hardware validation is pending.

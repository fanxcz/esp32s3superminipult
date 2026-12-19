"""Pult firmware manager. All flash writes require a verified backup."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import zipfile
from native_bundle import load_bundle
from datetime import datetime, timezone

TRANSFER_BAUD = 115200

SUPPORTED = {"esp32", "esp32s2", "esp32s3", "esp32c3", "esp32c6"}


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def esptool(port, *arguments):
    command = [sys.executable]
    if not getattr(sys, "frozen", False):
        command.append(str(Path(__file__).resolve()))
    baud = TRANSFER_BAUD if any(a in ("read-flash", "write-flash") for a in arguments) else 115200
    command.extend(("_esptool", "--port", port, "--baud", str(baud), *arguments))
    if baud != 115200 or "read-flash" in arguments or "write-flash" in arguments:
        print(f"ESP32 transfer at {baud} baud; please wait...", flush=True)
    result = subprocess.run(command, capture_output=True, text=True,
                            errors="replace", timeout=900)
    if result.returncode:
        raise RuntimeError(result.stdout + "\n" + result.stderr)
    return result.stdout + "\n" + result.stderr


def parse_device(output):
    chips = {chip.lower().replace("-", "") for chip in re.findall(
        r"(?:Chip type:\s*|Chip is\s+|Connected to\s+)(ESP32(?:-[A-Z0-9]+)?)(?=[\s(:]|$)",
        output, re.I)}
    capacities = {int(mb) for mb in re.findall(
        r"Detected flash size:\s*(\d+)\s*MB\b", output, re.I)}
    addresses = {mac.lower() for mac in re.findall(
        r"^\s*MAC(?: address)?:\s*((?:[0-9a-f]{2}:){5}[0-9a-f]{2})\s*$",
        output, re.I | re.M)}
    if len(chips) != 1 or len(capacities) != 1 or len(addresses) != 1:
        raise ValueError("Incomplete or conflicting device identity. No write performed.")
    chip = chips.pop()
    size = capacities.pop() * 1024 * 1024
    mac = addresses.pop()
    if mac in {"00:00:00:00:00:00", "ff:ff:ff:ff:ff:ff"}:
        raise ValueError("Invalid device MAC")
    if chip not in SUPPORTED or not 1 <= size // (1024 * 1024) <= 64:
        raise ValueError("Unsupported chip or flash size")
    return {"chip": chip, "flash_size": size, "mac": mac}


def ports():
    from serial.tools import list_ports
    return list(list_ports.comports())


def select_port(requested):
    if requested:
        return requested
    # Auto-select only a single native Espressif USB device. USB-UART bridges
    # are not unique to ESP32; those ports must be selected by the operator.
    candidates = [p.device for p in ports() if p.vid == 0x303A]
    if len(candidates) != 1:
        raise ValueError("Select an explicit --port after running list.")
    return candidates[0]


def inspect(port):
    return parse_device(esptool(port, "flash-id"))


def save_backup(port, directory, device):
    directory.mkdir(parents=True, exist_ok=True)
    stamp = datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S-%f")
    image = directory / f"{device['chip']}-{stamp}.bin"
    temporary = image.with_suffix(".partial")
    verification = image.with_suffix(".verify")
    try:
        esptool(port, "--chip", device["chip"], "read-flash", "0",
                str(device["flash_size"]), str(temporary))
        if temporary.stat().st_size != device["flash_size"]:
            raise ValueError("Incomplete backup")
        esptool(port, "--chip", device["chip"], "read-flash", "0",
                str(device["flash_size"]), str(verification))
        if verification.stat().st_size != device["flash_size"] or digest(temporary) != digest(verification):
            raise ValueError("Two independent backup reads differ; no write performed")
        if inspect(port) != device:
            raise ValueError("Device changed during backup")
        temporary.replace(image)
        manifest = image.with_suffix(".json")
        manifest.write_text(json.dumps({
            **device, "kind": "backup", "image": image.name, "sha256": digest(image), "verified_reads": 2,
        }, indent=2) + "\n", encoding="utf-8")
        return manifest
    finally:
        temporary.unlink(missing_ok=True)
        verification.unlink(missing_ok=True)


def validate_manifest(path, device, restore=False):
    data = json.loads(path.read_text(encoding="utf-8"))
    expected_kind = "backup" if restore else "firmware"
    if data.get("kind") != expected_kind or data.get("chip") != device["chip"]:
        raise ValueError("Manifest type or target mismatch")
    if data.get("flash_size") != device["flash_size"]:
        raise ValueError("Flash capacity mismatch")
    if restore and data.get("verified_reads", 2) != 2:
        raise ValueError("Backup verification incomplete")
    if restore and data.get("mac") != device["mac"]:
        raise ValueError("Backup belongs to a different device")
    name = data.get("image")
    if not isinstance(name, str) or Path(name).name != name or not name.endswith(".bin"):
        raise ValueError("Invalid image filename")
    image = path.parent / name
    if image.is_symlink() or not image.is_file():
        raise ValueError("Expected a regular firmware file")
    size = image.stat().st_size
    if size <= 0 or size > device["flash_size"] or (restore and size != device["flash_size"]):
        raise ValueError("Invalid image size")
    if not restore and data.get("offset") != 0:
        raise ValueError("Only merged flash images at offset zero are supported")
    if digest(image) != data.get("sha256"):
        raise ValueError("Image SHA-256 mismatch")
    return image


def write_firmware(port, manifest, directory, restore):
    device = inspect(port)
    image = validate_manifest(manifest, device, restore)
    expected_hash = digest(image)
    print(f"Target: {device['chip']}, {device['flash_size']} bytes")
    print("Writing this image may overwrite PULT files, settings and partitions.")
    if input("Type FLASH to continue: ") != "FLASH":
        raise RuntimeError("Cancelled")
    backup = save_backup(port, directory, device)
    print(f"Backup: {backup}")
    if inspect(port) != device:
        raise RuntimeError("Device changed after backup; write cancelled")
    # Copy to a private temporary location and verify again before writing.
    with tempfile.TemporaryDirectory(prefix="pult-flash-") as work:
        staged = Path(work) / image.name
        staged.write_bytes(image.read_bytes())
        if digest(staged) != expected_hash:
            raise ValueError("Image changed before write")
        output = esptool(port, "--chip", device["chip"], "write-flash", "0", str(staged))
        print(output)


def write_native_bundle(port, path, expected, directory, erase_all=False):
    manifest, files = load_bundle(path, expected)
    device = inspect(port)
    if device["chip"] != "esp32s3" or device["flash_size"] != 4194304:
        raise ValueError("This bundle requires ESP32-S3 with 4 MiB Flash")
    print("Target:", device["chip"], device["mac"], manifest["layout"])
    print("Experimental native image. This replaces the partition table and may overwrite files.")
    if erase_all:
        print("Full flash erase requested: all old files and settings will be removed.")
    if input("Type FLASH to continue: ") != "FLASH":
        raise RuntimeError("Cancelled")
    backup = save_backup(port, directory, device)
    print("Verified backup:", backup)
    if inspect(port) != device:
        raise ValueError("Device changed after backup")
    with tempfile.TemporaryDirectory(prefix="pult-native-") as work:
        args = []
        for offset, (_, image) in files:
            staged = Path(work) / f"{offset:08x}.bin"
            staged.write_bytes(image)
            args.extend((hex(offset), str(staged)))
        options = ["--erase-all"] if erase_all else []
        print(esptool(port, "--chip", device["chip"], "write-flash", *options, *args))


def menu():
    print("Pult 6 Native · Flasher")
    for port in ports():
        print(f"  {port.device}: {port.description}")
    port = input("Serial port (Enter for automatic selection): ").strip()
    print("1. Inspect board\n2. Back up flash\n3. Flash firmware\n4. Restore backup\n5. Flash native ZIP\n0. Exit")
    choice = input("Choose: ").strip()
    if choice == "0":
        return None
    actions = {"1": "inspect", "2": "backup", "3": "flash", "4": "restore", "5": "flash-native"}
    if choice not in actions:
        raise ValueError("Invalid choice")
    result = ["--port", port] if port else []
    result.append(actions[choice])
    if choice in {"3", "4"}:
        result.append(input("Manifest JSON path: ").strip().strip('"'))
    if choice == "5":
        result.extend((input("Native ZIP path: ").strip().strip('"'), "--sha256", input("Trusted ZIP SHA-256: ").strip()))
    return result


def main():
    global TRANSFER_BAUD
    if len(sys.argv) > 1 and sys.argv[1] == "_esptool":
        import esptool as tool
        tool.main(sys.argv[2:])
        return
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", help="Serial port, e.g. COM3")
    parser.add_argument("--baud", type=int, choices=[115200, 460800, 921600], default=115200, help="Transfer speed; chip identification remains at 115200")
    parser.add_argument("--backups", type=Path, default=Path.home() / "PultBackups")
    sub = parser.add_subparsers(dest="action", required=True)
    for name in ("list", "inspect", "backup"):
        sub.add_parser(name)
    for name in ("flash", "restore"):
        sub.add_parser(name).add_argument("manifest", type=Path)
    native = sub.add_parser("flash-native")
    native.add_argument("archive", type=Path)
    native.add_argument("--sha256", required=True)
    native.add_argument("--erase-all", action="store_true", help="After verified double backup, erase all flash before writing")
    try:
        arguments = menu() if len(sys.argv) == 1 else sys.argv[1:]
        if arguments is None:
            return
        args = parser.parse_args(arguments)
        TRANSFER_BAUD = args.baud
        if args.action == "list":
            for port in ports():
                print(f"{port.device}: {port.description}")
            return
        port = select_port(args.port)
        if args.action == "inspect":
            print(json.dumps(inspect(port), indent=2))
        elif args.action == "backup":
            print(save_backup(port, args.backups, inspect(port)))
        elif args.action == "flash-native":
            write_native_bundle(port, args.archive, args.sha256, args.backups, args.erase_all)
        else:
            write_firmware(port, args.manifest, args.backups, args.action == "restore")
    except (OSError, ValueError, KeyError, TypeError, zipfile.BadZipFile, RuntimeError, subprocess.SubprocessError) as error:
        parser.exit(1, f"ERROR: {error}\n")


if __name__ == "__main__":
    main()

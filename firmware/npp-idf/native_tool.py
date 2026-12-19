"""Build or package the experimental Arduino-free Pult S3 firmware.

Run in an activated ESP-IDF 5.5.2 environment. Packaging does not flash a board.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parent
CAPACITY = 4 * 1024 * 1024


def write_member(archive, name, data):
    # Stable ZIP metadata for the same IDF inputs on Windows and POSIX.
    entry = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
    entry.create_system = 3
    entry.external_attr = 0o100644 << 16
    archive.writestr(entry, data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)


def bundle(build: Path, destination: Path, app_name="pult_npp_idf.bin", metadata=None):
    build = build.resolve()
    data = json.loads((build / "flasher_args.json").read_text(encoding="utf-8"))
    files = data.get("flash_files")
    if not isinstance(files, dict) or not files:
        raise ValueError("Missing ESP-IDF flash file map")
    if data.get("extra_esptool_args", {}).get("chip") != "esp32s3":
        raise ValueError("Expected ESP32-S3 flash map")
    entries = []
    ranges = []
    names = set()
    for address, name in files.items():
        offset = int(address, 0)
        if not isinstance(name, str) or Path(name).is_absolute():
            raise ValueError("Invalid binary path")
        path = (build / name).resolve()
        relative = path.relative_to(build)
        if path.suffix != ".bin" or not path.is_file():
            raise ValueError("Missing firmware binary: " + name)
        raw = path.read_bytes()
        end = offset + len(raw)
        if not raw or offset < 0 or end > CAPACITY or offset % 4096:
            raise ValueError("Binary outside aligned 4 MiB flash range")
        if any(offset < hi and lo < end for lo, hi in ranges):
            raise ValueError("Overlapping firmware binaries")
        arc = relative.as_posix()
        if arc in names:
            raise ValueError("Duplicate firmware file")
        names.add(arc)
        ranges.append((offset, end))
        entries.append((offset, arc, raw))
    required = {"bootloader/bootloader.bin", "partition_table/partition-table.bin", app_name}
    if not required <= names:
        raise ValueError("Missing bootloader, partition table or application")
    app = next(raw for _, name, raw in entries if name == app_name)
    if len(app) < 24 or app[0] != 0xE9 or int.from_bytes(app[12:14], "little") != 9:
        raise ValueError("Application image is not ESP32-S3")
    if app[3] >> 4 != 2:
        raise ValueError("Application is not configured for 4 MiB flash")
    manifest = {
        "kind": "experimental-idf-multi-image",
        "chip": "esp32s3",
        "flash_size": CAPACITY,
        "layout": "idf-single-app-large",
        "hardware_validated": False,
        "requires_full_backup": True,
        "files": [
            {"offset": offset, "file": name, "size": len(raw), "sha256": hashlib.sha256(raw).hexdigest()}
            for offset, name, raw in sorted(entries)
        ],
    }
    if metadata is not None:
        manifest["candidate"] = metadata
        manifest["layout"] = metadata.get("layout", manifest["layout"])
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = destination.with_suffix(".tmp")
    try:
        with zipfile.ZipFile(temporary, "w", zipfile.ZIP_DEFLATED) as archive:
            for _, name, raw in sorted(entries):
                write_member(archive, name, raw)
            write_member(archive, "flasher_args.json", json.dumps(data, indent=2, sort_keys=True) + "\n")
            write_member(archive, "native-manifest.json", json.dumps(manifest, indent=2, sort_keys=True) + "\n")
            warning = "EXPERIMENTAL ESP32-S3 ONLY. Back up all 4 MiB before flashing. This layout is not FULL/STORAGE. No hardware validation.\n"
            if metadata and metadata.get("factory_storage_image"):
                warning += "FACTORY FAT IMAGE: writing this bundle replaces the file volume. Never use as a data-preserving update.\n"
            write_member(archive, "README.txt", warning)
        temporary.replace(destination)
    finally:
        if temporary.exists():
            temporary.unlink()
    return destination


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("build", "package", "monitor"))
    parser.add_argument("--npp", default=os.environ.get("NPP_COMPILER", "npp"))
    parser.add_argument("--port")
    parser.add_argument("--output", type=Path, default=ROOT / "dist/pult-native-idf-esp32s3.zip")
    args = parser.parse_args()
    if args.command == "package":
        print(bundle(ROOT / "build", args.output))
        return
    idf_path = os.environ.get("IDF_PATH")
    if not idf_path:
        parser.error("Activate ESP-IDF 5.5.2 first")
    idf = Path(idf_path) / "tools/idf.py"
    if not idf.is_file():
        parser.error("IDF_PATH does not contain tools/idf.py")
    cmd = [sys.executable, str(idf)]
    if args.command == "monitor":
        if not args.port:
            parser.error("--port is required for monitor")
        subprocess.run(cmd + ["-p", args.port, "monitor"], cwd=ROOT, check=True)
        return
    compiler = shutil.which(args.npp)
    if compiler is None:
        parser.error("Set --npp to the N++ compiler executable")
    env = dict(os.environ, NPP_COMPILER=str(Path(compiler).resolve()))
    subprocess.run(cmd + ["set-target", "esp32s3"], cwd=ROOT, env=env, check=True)
    subprocess.run(cmd + ["build"], cwd=ROOT, env=env, check=True)
    print(bundle(ROOT / "build", args.output))


if __name__ == "__main__":
    main()

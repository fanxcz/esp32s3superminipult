"""Verify the exact five native firmware bundles, then build a release-candidate inventory."""
import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import shutil
import tomllib
import zipfile
import sys
import struct

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools/flasher"))
from native_bundle import load_bundle

ROOT = Path(__file__).resolve().parents[1]
PROFILES = {
    "usb": "idf-single-app-large",
    "ble": "idf-single-app-large",
    "storage": "idf-native-fat-factory",
    "ota": "idf-native-dual-ota",
    "msc": "idf-native-msc-readonly",
}
CAPACITY = 4 * 1024 * 1024


def digest(data):
    return hashlib.sha256(data).hexdigest()


def validate(path, profile, expected, source):
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        if len(set(names)) != len(names):
            raise ValueError(f"{path}: duplicate ZIP member")
        for info in archive.infolist():
            name = PurePosixPath(info.filename)
            if name.is_absolute() or ".." in name.parts or "\\" in info.filename or info.file_size > CAPACITY:
                raise ValueError(f"{path}: unsafe archive member")
        manifest = json.loads(archive.read("native-manifest.json"))
        candidate = manifest["candidate"]
        if (manifest["chip"], manifest["flash_size"], manifest["layout"]) != ("esp32s3", CAPACITY, PROFILES[profile]):
            raise ValueError(f"{path}: wrong board or partition profile")
        if manifest.get("hardware_validated") is not False or manifest.get("requires_full_backup") is not True:
            raise ValueError(f"{path}: unsupported hardware validation claim")
        for field in ("version", "protocol", "compiler_commit", "sdk_commit"):
            if candidate[field] != expected[field]:
                raise ValueError(f"{path}: metadata mismatch: {field}")
        if candidate.get("source_commit") != source:
            raise ValueError(f"{path}: wrong source commit")
        if bool(candidate.get("ble_mailbox")) != (profile == "ble"):
            raise ValueError(f"{path}: wrong BLE flag")
        if bool(candidate.get("factory_storage_image")) != (profile in ("storage", "msc")):
            raise ValueError(f"{path}: missing factory storage warning")
        flash_map = json.loads(archive.read("flasher_args.json"))["flash_files"]
        offsets = {}
        ranges = []
        declared = set()
        for item in manifest["files"]:
            name, offset, size = item["file"], item["offset"], item["size"]
            if name in declared or not isinstance(offset, int) or not isinstance(size, int):
                raise ValueError(f"{path}: repeated or invalid image")
            if offset < 0 or offset % 4096 or size <= 0 or offset + size > CAPACITY:
                raise ValueError(f"{path}: image outside flash")
            if any(offset < hi and lo < offset + size for lo, hi in ranges):
                raise ValueError(f"{path}: image overlaps")
            ranges.append((offset, offset + size))
            raw = archive.read(name)
            if len(raw) != size or digest(raw) != item["sha256"]:
                raise ValueError(f"{path}: SHA256 or length mismatch")
            declared.add(name)
            offsets[offset] = name
        if offsets != {int(k, 0): v for k, v in flash_map.items()}:
            raise ValueError(f"{path}: inconsistent flash map")
        if offsets.get(0) != "bootloader/bootloader.bin" or offsets.get(0x8000) != "partition_table/partition-table.bin" or offsets.get(0x10000) != "pult_native.bin":
            raise ValueError(f"{path}: required flash images missing")
        if set(names) != declared | {"native-manifest.json", "flasher_args.json", "README.txt"}:
            raise ValueError(f"{path}: unexpected ZIP member")
        if profile == "ota" and 0xd000 not in offsets:
            raise ValueError(f"{path}: missing OTA metadata")
        if (profile == "storage" and 0x170000 not in offsets) or (profile == "msc" and 0x230000 not in offsets):
            raise ValueError(f"{path}: missing factory volume")
        app_bytes = len(archive.read("pult_native.bin"))
        if profile == "storage" and app_bytes > 0x160000:
            raise ValueError(f"{path}: storage application exceeds its size budget")
    return {"profile": profile, "file": path.name, "size": path.stat().st_size, "app_bytes": app_bytes,
            "sha256": digest(path.read_bytes()), "layout": PROFILES[profile]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--artifacts", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--source", required=True)
    args = parser.parse_args()
    if not re.fullmatch(r"[a-f0-9]{40}", args.source):
        parser.error("Expected a complete source commit SHA")
    with (ROOT / "firmware/native/pult.toml").open("rb") as stream:
        expected = tomllib.load(stream)
    args.output.mkdir(parents=True, exist_ok=True)
    entries = []
    for profile in PROFILES:
        files = list(args.artifacts.rglob(f"pult-6-native-esp32s3-{profile}-dev.zip"))
        if len(files) != 1:
            raise ValueError(f"Expected exactly one {profile} bundle, got {len(files)}")
        record = validate(files[0], profile, expected, args.source)
        # Run the same last-mile validation that must succeed before a user can flash.
        _, images = load_bundle(files[0], record["sha256"])
        table = images[0x8000][1]
        slots = []
        for offset in range(0, len(table) - 31, 32):
            magic, kind, _, _, size = struct.unpack_from("<HBBII", table, offset)
            if magic != 0x50AA:
                break
            if kind == 0:
                slots.append(size)
        if len(slots) != (2 if profile == "ota" else 1) or record["app_bytes"] > min(slots):
            raise ValueError(f"{profile}: application does not fit every required partition")
        record["slot_bytes"] = slots
        record["free_app_bytes"] = min(slots) - record["app_bytes"]
        shutil.copyfile(files[0], args.output / files[0].name)
        entries.append(record)
    inventory = {
        "target_version": "6.0.0",
        "build_version": expected["version"],
        "source_commit": args.source,
        "compiler_commit": expected["compiler_commit"],
        "sdk_commit": expected["sdk_commit"],
        "hardware_validated": False,
        "stable_release_allowed": False,
        "assets": entries,
    }
    (args.output / "candidate.json").write_text(json.dumps(inventory, indent=2) + "\n", encoding="utf-8")
    (args.output / "SHA256SUMS.txt").write_text(
        "".join(f"{e['sha256']}  {e['file']}\n" for e in entries), encoding="utf-8")
    print("Validated all five candidate firmware bundles; hardware gate remains open.")


if __name__ == "__main__":
    main()

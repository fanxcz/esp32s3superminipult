"""Package Pult 6 development images with the validated multi-image tool."""
import argparse
import importlib.util
import json
import os
import re
import struct
from pathlib import Path
import tomllib

ROOT = Path(__file__).resolve().parent
SPEC = importlib.util.spec_from_file_location("pult_legacy_bundle", ROOT.parent / "npp-idf/native_tool.py")
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


def commit_id(value):
    if not re.fullmatch(r"[a-f0-9]{40}", value):
        raise argparse.ArgumentTypeError("Expected a full lowercase Git SHA")
    return value


def validate_storage_profile(build, requested, ota=False, msc=False):
    if sum((requested, ota, msc)) > 1:
        raise ValueError("FAT and dual OTA are mutually exclusive on this board")
    root = Path(build).resolve()
    data = json.loads((root / "flasher_args.json").read_text(encoding="utf-8"))
    files = {int(offset, 0): name for offset, name in data["flash_files"].items()}
    table_path = (root / files[0x8000]).resolve()
    table_path.relative_to(root)
    table = table_path.read_bytes()
    found = None
    disk = None
    slots = {}
    ota_data = None
    ranges = []
    for offset in range(0, len(table) - 31, 32):
        magic, kind, subtype, start, size, name, flags = struct.unpack_from("<HBBII16sI", table, offset)
        if magic != 0x50aa:
            break
        label = name.split(b"\0", 1)[0]
        if start < 0x9000 or not size or start + size > 0x400000:
            raise ValueError("Partition outside flash")
        if any(start < end and lo < start + size for lo, end in ranges):
            raise ValueError("Overlapping partitions")
        ranges.append((start, start + size))
        if kind == 0:
            if subtype in slots:
                raise ValueError("Duplicate app subtype")
            slots[subtype] = (start, size)
        if kind == 1 and subtype == 0:
            if ota_data is not None:
                raise ValueError("Duplicate OTA metadata partition")
            ota_data = (start, size)
        if label == b"nppdisk":
            if disk is not None:
                raise ValueError("Duplicate MSC partition")
            disk = (kind, subtype, start, size)
        if label == b"nppfat":
            if found is not None:
                raise ValueError("duplicate nppfat partition")
            found = (kind, subtype, start, size)
    if msc:
        if disk != (1, 0x81, 0x230000, 0x1c0000) or 0x230000 not in files:
            raise ValueError("MSC requires the dedicated raw FAT factory image")
        image = (root / files[0x230000]).resolve()
        image.relative_to(root)
        with image.open("rb") as stream:
            boot = stream.read(512)
        if image.stat().st_size != 0x1c0000 or len(boot) != 512 or boot[510:512] != b"\x55\xaa" or int.from_bytes(boot[11:13], "little") != 512:
            raise ValueError("Invalid raw FAT factory image")
    elif disk is not None:
        raise ValueError("Raw USB disk requires --msc")
    if ota:
        if slots != {0x10: (0x10000, 0x1e0000), 0x11: (0x1f0000, 0x1e0000)} or ota_data != (0xd000, 0x2000):
            raise ValueError("OTA profile requires two expected application slots and otadata")
        if 0x10000 not in files or 0xd000 not in files:
            raise ValueError("OTA factory bundle requires the initial application and otadata image")
    elif any(subtype in slots for subtype in range(0x10, 0x20)) or ota_data is not None:
        raise ValueError("Dual-slot image requires --ota")
    if requested:
        if slots.get(0) != (0x10000, 0x160000) or found != (1, 0x81, 0x170000, 0x280000) or 0x170000 not in files:
            raise ValueError("storage profile requires the expected FAT partition and factory image")
        image = (root / files[0x170000]).resolve()
        image.relative_to(root)
        if not 0 < image.stat().st_size <= 0x280000:
            raise ValueError("invalid factory FAT image")
    elif found is not None:
        raise ValueError("storage image requires --storage to label its factory partition correctly")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["package"])
    parser.add_argument("--build", type=Path, default=ROOT / "build")
    parser.add_argument("--output", type=Path, default=ROOT / "dist/pult-6-native-esp32s3-dev.zip")
    parser.add_argument("--ble", action="store_true")
    parser.add_argument("--storage", action="store_true")
    parser.add_argument("--ota", action="store_true")
    parser.add_argument("--msc", action="store_true")
    parser.add_argument("--local-npp-commit", type=commit_id,
                        help="Base revision of the local compiler and SDK (not for pinned CI releases)")
    parser.add_argument("--local-source-commit", type=commit_id,
                        help="Pult source revision for a local development build")
    args = parser.parse_args()
    validate_storage_profile(args.build, args.storage, args.ota, args.msc)
    if args.ble and (args.storage or args.ota or args.msc):
        parser.error("Choose one profile; combined profiles are not validated")
    with (ROOT / "pult.toml").open("rb") as stream:
        metadata = tomllib.load(stream)
    if (args.local_source_commit or args.local_npp_commit) and os.environ.get("GITHUB_ACTIONS"):
        parser.error("CI candidates must use the pinned toolchain and CI source revision")
    if args.local_source_commit:
        metadata["local_development_build"] = True
    if args.local_npp_commit:
        metadata.update(compiler_commit=args.local_npp_commit, sdk_commit=args.local_npp_commit,
                        local_development_build=True)
    source = args.local_source_commit or os.environ.get("GITHUB_SHA")
    if source:
        if not re.fullmatch(r"[a-f0-9]{40}", source):
            raise ValueError("Invalid source commit SHA")
        metadata["source_commit"] = source
    metadata["ble_mailbox"] = args.ble
    if args.ota:
        metadata["layout"] = "idf-native-dual-ota"
    if args.msc:
        metadata["layout"] = "idf-native-msc-readonly"
        metadata["factory_storage_image"] = True
    if args.storage:
        metadata["layout"] = "idf-native-fat-factory"
        metadata["factory_storage_image"] = True
    print(MODULE.bundle(args.build, args.output, "pult_native.bin", metadata))


if __name__ == "__main__":
    main()

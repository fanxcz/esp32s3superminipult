"""Read and validate a trusted Pult Native multi-image ZIP without extracting paths."""
import hashlib
import io
import json
from pathlib import Path, PurePosixPath
import re
import struct
import zipfile

CAPACITY = 4 * 1024 * 1024
LAYOUTS = {"idf-single-app-large", "idf-native-fat-factory", "idf-native-dual-ota", "idf-native-msc-readonly"}


def load_bundle(path, expected):
    if not isinstance(expected, str) or not re.fullmatch(r"[a-f0-9]{64}", expected):
        raise ValueError("Provide the trusted ZIP SHA-256 (64 lowercase hex characters)")
    with Path(path).open("rb") as stream:
        raw = stream.read(8 * 1024 * 1024 + 1)
    if len(raw) > 8 * 1024 * 1024 or hashlib.sha256(raw).hexdigest() != expected:
        raise ValueError("ZIP too large or SHA-256 mismatch")
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        members = archive.infolist()
        names = {m.filename for m in members}
        if len(members) > 32 or len(members) != len(names) or sum(m.file_size for m in members) > CAPACITY + 65536:
            raise ValueError("Unexpected archive expansion")
        for m in members:
            if (m.is_dir() or not re.fullmatch(r"[a-zA-Z0-9_./-]+", m.filename)
                    or PurePosixPath(m.filename).is_absolute()
                    or any(p in ("", ".", "..") for p in m.filename.split("/"))
                    or m.flag_bits & 1 or m.file_size > CAPACITY):
                raise ValueError("Unsafe ZIP member")
        manifest = json.loads(archive.read("native-manifest.json"))
        if (manifest["kind"] != "experimental-idf-multi-image" or manifest["chip"] != "esp32s3"
                or manifest["flash_size"] != CAPACITY or manifest["layout"] not in LAYOUTS
                or manifest["requires_full_backup"] is not True):
            raise ValueError("Unsupported native firmware bundle")
        candidate = manifest["candidate"]
        if (candidate["protocol"] != 6 or candidate["board"] != "esp32s3"
                or candidate["flash_bytes"] != CAPACITY or not candidate["version"].startswith("6.0.0-")):
            raise ValueError("Unexpected native candidate identity")
        files = {}
        ranges = []
        declared = set()
        for item in manifest["files"]:
            name, offset, size = item["file"], item["offset"], item["size"]
            if (name in declared or not name.endswith(".bin") or type(offset) is not int or type(size) is not int
                    or offset < 0 or offset % 4096 or size <= 0 or offset + size > CAPACITY
                    or any(offset < hi and lo < offset + size for lo, hi in ranges)):
                raise ValueError("Invalid or overlapping image")
            image = archive.read(name)
            if len(image) != size or hashlib.sha256(image).hexdigest() != item["sha256"]:
                raise ValueError("Image SHA-256 or length mismatch")
            files[offset] = (name, image)
            ranges.append((offset, offset + size))
            declared.add(name)
        if names != declared | {"native-manifest.json", "flasher_args.json", "README.txt"}:
            raise ValueError("Unexpected ZIP members")
        metadata = json.loads(archive.read("flasher_args.json"))
        if metadata["extra_esptool_args"]["chip"] != "esp32s3":
            raise ValueError("Wrong flash map target")
        if {int(k, 0): v for k, v in metadata["flash_files"].items()} != {o: n for o, (n, _) in files.items()}:
            raise ValueError("Flash map mismatch")
        if any(files.get(offset, ("", b""))[0] != name for offset, name in (
                (0, "bootloader/bootloader.bin"), (0x8000, "partition_table/partition-table.bin"),
                (0x10000, "pult_native.bin"))):
            raise ValueError("Missing bootloader, partition table or application")
        app = files[0x10000][1]
        if len(app) < 24 or app[0] != 0xe9 or int.from_bytes(app[12:14], "little") != 9 or app[3] >> 4 != 2:
            raise ValueError("Expected ESP32-S3 4 MiB application")
        partitions = {}
        table = files[0x8000][1]
        for offset in range(0, len(table)-31, 32):
            magic, kind, subtype, start, size, label, flags = struct.unpack_from("<HBBII16sI", table, offset)
            if magic != 0x50aa:
                break
            if (start < 0x9000 or start % 4096 or not size or start+size > CAPACITY
                    or any(start < a+n and a < start+size for a,n,_,_ in partitions.values())):
                raise ValueError("Invalid partition geometry")
            name = label.split(b"\0",1)[0].decode("ascii")
            if name in partitions:
                raise ValueError("Duplicate partition label")
            partitions[name] = (start,size,kind,subtype)
        layout = manifest["layout"]
        if layout == "idf-native-dual-ota":
            if partitions.get("ota_0") != (0x10000,0x1e0000,0,0x10) or partitions.get("ota_1") != (0x1f0000,0x1e0000,0,0x11) or partitions.get("otadata") != (0xd000,0x2000,1,0) or 0xd000 not in files:
                raise ValueError("Incorrect OTA layout")
        elif layout in ("idf-native-fat-factory", "idf-native-msc-readonly"):
            label = "nppfat" if layout == "idf-native-fat-factory" else "nppdisk"
            geometry = partitions.get(label)
            allowed = {(0x230000,0x1c0000,1,0x81)}
            if label == "nppfat":
                allowed.add((0x170000,0x280000,1,0x81))
            if geometry not in allowed or geometry[0] not in files:
                raise ValueError("Incorrect storage layout")
        expected_offsets = {0, 0x8000, 0x10000}
        if layout == "idf-native-dual-ota":
            expected_offsets.add(0xd000)
        else:
            factory = partitions.get("factory")
            if not factory or factory[0] != 0x10000 or factory[2:] != (0, 0):
                raise ValueError("Expected a factory application at 0x10000")
            if layout != "idf-single-app-large":
                expected_offsets.add(geometry[0])
        if set(files) != expected_offsets:
            raise ValueError("Unexpected write outside the selected profile")
        for offset, (_, image) in files.items():
            if offset == 0:
                if len(image) > 0x8000 or image[0] != 0xe9:
                    raise ValueError("Invalid bootloader")
            elif offset == 0x8000:
                if len(image) > 0x1000:
                    raise ValueError("Invalid partition table size")
            elif not any(offset == a and len(image) <= n for a,n,_,_ in partitions.values()):
                raise ValueError("Image must begin at a declared partition and fit it")
        return manifest, sorted(files.items())

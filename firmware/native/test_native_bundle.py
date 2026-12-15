import json
from pathlib import Path
import struct
import tempfile
import unittest
from native_tool import validate_storage_profile


class StoragePackage(unittest.TestCase):
    def make(self, root, storage):
        table = bytearray()
        table.extend(struct.pack("<HBBII16sI", 0x50aa, 0, 0, 0x10000, 0x220000, b"factory", 0))
        files = {"0x8000": "partitions.bin"}
        if storage:
            table.extend(struct.pack("<HBBII16sI", 0x50aa, 1, 0x81, 0x230000, 0x1c0000, b"nppfat", 0))
            files["0x230000"] = "fat.bin"
            (root / "fat.bin").write_bytes(b"factory")
        (root / "partitions.bin").write_bytes(table)
        (root / "flasher_args.json").write_text(json.dumps({"flash_files": files}))

    def test_ota_labels(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            entries = [
                (1, 0, 0xd000, 0x2000, b"otadata"),
                (0, 0x10, 0x10000, 0x1e0000, b"ota_0"),
                (0, 0x11, 0x1f0000, 0x1e0000, b"ota_1"),
            ]
            table = b"".join(struct.pack("<HBBII16sI", 0x50aa, kind, subtype, offset, size, name, 0)
                             for kind, subtype, offset, size, name in entries)
            (root / "partitions.bin").write_bytes(table)
            (root / "flasher_args.json").write_text(json.dumps({"flash_files": {
                "0x8000": "partitions.bin", "0xd000": "ota.bin", "0x10000": "app.bin"
            }}))
            validate_storage_profile(root, False, True)
            with self.assertRaises(ValueError):
                validate_storage_profile(root, False)
            with self.assertRaises(ValueError):
                validate_storage_profile(root, True, True)
            (root / "partitions.bin").write_bytes(table[:-32])
            with self.assertRaises(ValueError):
                validate_storage_profile(root, False, True)

    def test_labels(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.make(root, False)
            validate_storage_profile(root, False)
            with self.assertRaises(ValueError):
                validate_storage_profile(root, True)
            self.make(root, True)
            validate_storage_profile(root, True)
            with self.assertRaises(ValueError):
                validate_storage_profile(root, False)
            (root / "fat.bin").write_bytes(b"")
            with self.assertRaises(ValueError):
                validate_storage_profile(root, True)


if __name__ == "__main__":
    unittest.main()

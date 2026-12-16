import json
from pathlib import Path
import struct
import tempfile
import unittest
from native_tool import validate_storage_profile


class StoragePackage(unittest.TestCase):
    def make(self, root, storage, msc=False):
        table = bytearray()
        table.extend(struct.pack("<HBBII16sI", 0x50aa, 0, 0, 0x10000, 0x220000 if msc else 0x160000, b"factory", 0))
        files = {"0x8000": "partitions.bin"}
        if storage:
            table.extend(struct.pack("<HBBII16sI", 0x50aa, 1, 0x81, 0x230000 if msc else 0x170000, 0x1c0000 if msc else 0x280000, b"nppfat", 0))
            files["0x230000" if msc else "0x170000"] = "fat.bin"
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

    def test_msc_labels(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.make(root, True, msc=True)
            table = (root / "partitions.bin").read_bytes()
            # Replace the complete 16-byte label with nppdisk.
            table = bytearray(table)
            table[44:60] = b"nppdisk" + bytes(9)
            (root / "partitions.bin").write_bytes(table)
            image = bytearray(0x1c0000)
            image[11:13] = (512).to_bytes(2, "little")
            image[510:512] = bytes.fromhex("55aa")
            (root / "fat.bin").write_bytes(image)
            validate_storage_profile(root, False, False, True)
            with self.assertRaises(ValueError):
                validate_storage_profile(root, False)
            with self.assertRaises(ValueError):
                validate_storage_profile(root, True, False, True)
            image[510] = 0
            (root / "fat.bin").write_bytes(image)
            with self.assertRaises(ValueError):
                validate_storage_profile(root, False, False, True)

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

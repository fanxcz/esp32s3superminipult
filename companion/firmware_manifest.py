"""Create a flasher manifest only for a merged image with a matching app header."""
import hashlib
import json
from pathlib import Path

CHIP_IDS = {"esp32": 0, "esp32s2": 2, "esp32c3": 5, "esp32s3": 9, "esp32c6": 13}


def create_manifest(output: Path, sketch_name: str, chip: str):
    app = output / f"{sketch_name}.ino.bin"
    merged = output / f"{sketch_name}.ino.merged.bin"
    if not merged.exists():
        print("No merged binary exported; use the documented board-specific flash method.")
        return
    with app.open("rb") as stream:
        header = stream.read(24)
    if len(header) != 24 or header[0] != 0xE9:
        raise ValueError("Invalid ESP application header")
    if int.from_bytes(header[12:14], "little") != CHIP_IDS[chip]:
        raise ValueError("Application chip ID does not match the requested build")
    size_code = header[3] >> 4
    if size_code > 6:
        raise ValueError("Unsupported flash size in application header")
    capacity = (1 << size_code) * 1024 * 1024
    if not 0 < merged.stat().st_size <= capacity:
        raise ValueError("Merged firmware exceeds configured flash capacity")
    with merged.open("rb") as stream:
        checksum = hashlib.sha256(stream.read()).hexdigest()
    data = {"kind": "firmware", "version": "5.0.0", "chip": chip, "flash_size": capacity, "offset": 0,
            "image": merged.name, "sha256": checksum}
    path = output / "firmware.json"
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    print(f"Flash manifest: {path}")

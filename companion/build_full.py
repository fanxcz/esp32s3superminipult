"""Compile the full ESP32-S3 firmware in Arduino or N++ policy mode."""
import argparse
from pathlib import Path
import shutil
import subprocess
import tempfile
from firmware_manifest import create_manifest

ROOT = Path(__file__).resolve().parents[1]
SKETCH = ROOT / "firmware" / "esp32_hid"
FQBN = ("esp32:esp32:esp32s3:USBMode=default,CDCOnBoot=default,UploadMode=cdc,"
        "PSRAM=disabled,FlashSize=4M,PartitionScheme=min_spiffs")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--engine", choices=("arduino", "npp"), default="arduino")
    parser.add_argument("--npp", default="npp")
    parser.add_argument("--arduino-cli", default="arduino-cli")
    args = parser.parse_args()
    output = ROOT / "dist" / "full" / args.engine
    with tempfile.TemporaryDirectory(prefix="pult-full-") as directory:
        staged = Path(directory) / "esp32_hid"
        shutil.copytree(SKETCH, staged)
        if args.engine == "npp":
            source = ROOT / "firmware" / "npp" / "full.npp"
            generated = subprocess.check_output(
                [args.npp, "emit-embedded-c", str(source)], text=True
            )
            (staged / "policy.c").write_text(generated, encoding="utf-8")
            (staged / "FirmwareMode.h").write_text(
                "#pragma once\n#define PULT_NPP_FIRMWARE 1\n", encoding="utf-8"
            )
        subprocess.run(
            [args.arduino_cli, "compile", "--fqbn", FQBN, "--output-dir", str(output), str(staged)],
            check=True,
        )
    create_manifest(output, "esp32_hid", "esp32s3")


if __name__ == "__main__":
    main()

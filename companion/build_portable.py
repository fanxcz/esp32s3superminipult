"""Build the Arduino or N++ portable firmware in an isolated sketch directory."""

import argparse
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
from firmware_manifest import create_manifest

ROOT = Path(__file__).resolve().parents[1]
SKETCH = ROOT / "firmware" / "portable"
NPP_SOURCE = ROOT / "firmware" / "npp" / "pult.npp"
PROFILES = json.loads((SKETCH / "boards" / "profiles.json").read_text(encoding="utf-8"))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("chip", choices=PROFILES)
    parser.add_argument("--engine", choices=("arduino", "npp"), default="arduino")
    parser.add_argument("--arduino-cli", default="arduino-cli")
    parser.add_argument("--npp", default="npp")
    args = parser.parse_args()
    output = ROOT / "dist" / ("portable" if args.engine == "arduino" else "npp") / args.chip
    with tempfile.TemporaryDirectory(prefix="pult-build-") as directory:
        staged = Path(directory) / "portable"
        shutil.copytree(SKETCH, staged)
        if args.engine == "npp":
            generated = subprocess.check_output(
                [args.npp, "emit-embedded-c", str(NPP_SOURCE)], text=True
            )
            (staged / "policy.c").write_text(generated, encoding="utf-8")
            (staged / "FirmwareMode.h").write_text(
                "#pragma once\n#define PULT_NPP_FIRMWARE 1\n", encoding="utf-8"
            )
        subprocess.run(
            [args.arduino_cli, "compile", "--fqbn", PROFILES[args.chip]["fqbn"],
             "--output-dir", str(output), str(staged)],
            check=True,
        )
    create_manifest(output, "portable", args.chip)


if __name__ == "__main__":
    main()

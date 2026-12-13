"""Compile one supported chip profile with Arduino CLI."""

import argparse
import json
from pathlib import Path
import subprocess


ROOT = Path(__file__).resolve().parents[1]
SKETCH = ROOT / "firmware" / "portable"
PROFILES = json.loads((SKETCH / "boards" / "profiles.json").read_text())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("chip", choices=PROFILES)
    parser.add_argument("--arduino-cli", default="arduino-cli")
    args = parser.parse_args()
    subprocess.run(
        [args.arduino_cli, "compile", "--fqbn", PROFILES[args.chip]["fqbn"],
         "--output-dir", str(ROOT / "dist" / "portable" / args.chip), str(SKETCH)],
        check=True,
    )


if __name__ == "__main__":
    main()

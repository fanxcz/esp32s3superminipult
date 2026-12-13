"""Install the optional desktop tools in a local virtual environment."""
from pathlib import Path
import os
import subprocess
import sys
import venv

ROOT = Path(__file__).resolve().parents[1]


def main():
    if sys.version_info < (3, 11):
        raise SystemExit("Python 3.11 or later is required.")
    environment = ROOT / ".pult-venv"
    venv.EnvBuilder(with_pip=True).create(environment)
    python = environment / ("Scripts/python.exe" if os.name == "nt" else "bin/python")
    subprocess.run([str(python), "-m", "pip", "install",
                    "-r", str(ROOT / "companion" / "requirements.txt"),
                    "-r", str(ROOT / "companion" / "screen-requirements.txt"),
                    "-r", str(ROOT / "tools" / "flasher" / "requirements.txt")], check=True)
    print(f"Ready. Python: {python}")
    print("See docs/pult-5.md for commands.")


if __name__ == "__main__":
    main()

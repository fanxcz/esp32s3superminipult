"""Package Pult 6 development images with the validated multi-image tool."""
import argparse
import importlib.util
from pathlib import Path
import tomllib

ROOT = Path(__file__).resolve().parent
SPEC = importlib.util.spec_from_file_location("pult_legacy_bundle", ROOT.parent / "npp-idf/native_tool.py")
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["package"])
    parser.add_argument("--build", type=Path, default=ROOT / "build")
    parser.add_argument("--output", type=Path, default=ROOT / "dist/pult-6-native-esp32s3-dev.zip")
    parser.add_argument("--ble", action="store_true")
    parser.add_argument("--storage", action="store_true")
    args = parser.parse_args()
    with (ROOT / "pult.toml").open("rb") as stream:
        metadata = tomllib.load(stream)
    metadata["ble_mailbox"] = args.ble
    if args.storage:
        metadata["layout"] = "idf-native-fat-factory"
        metadata["factory_storage_image"] = True
    print(MODULE.bundle(args.build, args.output, "pult_native.bin", metadata))


if __name__ == "__main__":
    main()

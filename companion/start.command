#!/bin/sh
set -eu
cd "$(dirname "$0")"
PYTHON=${PYTHON:-python3}
if ! "$PYTHON" -c 'import sys, tkinter; assert sys.version_info >= (3,10)' 2>/dev/null; then
    echo "Install Python 3.10+ and Tk (Ubuntu: sudo apt install python3-tk python3-venv; macOS: python.org)."
    exit 1
fi
envdir="${XDG_DATA_HOME:-$HOME/.local/share}/pult6/venv"
if [ "${1:-}" = "--usb" ]; then
    "$PYTHON" -m venv "$envdir"
    "$envdir/bin/python" -m pip install -r usb-requirements.txt
fi
if [ -x "$envdir/bin/python" ]; then PYTHON="$envdir/bin/python"; fi
exec "$PYTHON" pult_native.py gui

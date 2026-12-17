#!/bin/sh
# Local, offline smoke test. Run from the repository root with N++ built.
set -eu
compiler=${1:-../npp/build/npp}
sdk=${2:-../npp}
python=${PYTHON:-python3}
"$python" tests/test_panel_codec.py
node tests/test_panel_model.js
"$python" tests/panel_browser.py
if [ -z "${DISPLAY:-}" ] && command -v xvfb-run >/dev/null; then
    xvfb-run -a "${TK_PYTHON:-$python}" tests/test_panel_desktop.py
else
    "${TK_PYTHON:-$python}" tests/test_panel_desktop.py
fi
sh ci/check-controller.sh "$compiler" "$sdk"
"$python" "$sdk/native/test_signal_lab.py" "$compiler" .

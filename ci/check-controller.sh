#!/bin/sh
# Run from any directory with paths to the compiler and N++ checkout.
set -eu
compiler=${1:?expected npp executable}
sdk=${2:?expected N++ source directory}
root=$(CDPATH= cd -- "$(dirname -- "$0")/../firmware/native" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export NPP_STD_DIR="$sdk/native/idf/stdlib"
test -d "$NPP_STD_DIR" || { echo "Missing SDK: $NPP_STD_DIR" >&2; exit 1; }
"$compiler" emit-embedded-c "$root/main/controller.npp" > "$tmp/controller.c"
"${CC:-cc}" -std=c11 -Wall -Wextra -Werror "$tmp/controller.c" "$root/test_controller.c" -o "$tmp/test"
"$tmp/test"

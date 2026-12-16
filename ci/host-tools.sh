#!/bin/sh
set -eu

# ESP-IDF images may already include the complete host toolchain.
if command -v cmake >/dev/null && command -v g++ >/dev/null &&
   command -v cc >/dev/null && command -v ninja >/dev/null; then
    exit 0
fi

# During Ubuntu mirror rotation Packages.gz can disagree with Release.
# Refresh the entire index on retry and keep APT integrity checks enabled.
for delay in 10 30 60; do
    if apt-get -o APT::Update::Error-Mode=any update; then
        exec apt-get -o Acquire::Retries=3 install -y cmake g++ ninja-build
    fi
    sleep "$delay"
done
apt-get -o APT::Update::Error-Mode=any update
exec apt-get -o Acquire::Retries=3 install -y cmake g++ ninja-build

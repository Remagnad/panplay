#!/bin/sh
# Fetch the pinned Microsoft D3D12 Multithreading sample data file.
set -eu

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$HERE/.." && pwd)
OUT=${DX12_ASSETS_DIR:-$ROOT/.ci/dx12-test-assets\}
FILE=SquidRoom.bin
SHA256=02c3d5421b4d4714971bd34e5416e9de619f993510da4c66192b15653858e0aa
URL=https://raw.githubusercontent.com/microsoft/DirectX-Graphics-Samples/0f86e460bec17ed5231549748599a91ca5093132/Samples/Desktop/D3D12Multithreading/src/SquidRoom.bin

mkdir -p "$OUT"
DEST=$OUT/$FILE
if [ -f "$DEST" ] && printf '%s  %s\n' "$SHA256" "$DEST" | sha256sum -c --status; then
    echo "Using checksum-verified $DEST"
    exit 0
fi

TMP=$DEST.part
trap 'rm -f "$TMP"' EXIT HUP INT TERM
curl --fail --location --retry 3 --retry-all-errors --output "$TMP" "$URL"
printf '%s  %s\n' "$SHA256" "$TMP" | sha256sum -c -
mv "$TMP" "$DEST"
trap - EXIT HUP INT TERM
echo "OK fetched $DEST"

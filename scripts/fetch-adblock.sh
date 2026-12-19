#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/app/src/main/assets/addons/adblocker-ultimate"
XPI="$ROOT/third_party/adblocker_ultimate.xpi"
mkdir -p "$DEST" "$ROOT/third_party"
curl -fsSL -A "Mozilla/5.0" -o "$XPI" \
  "https://addons.mozilla.org/firefox/downloads/latest/adblockultimate%40adblockultimate.net/latest.xpi"
rm -rf "$DEST"
mkdir -p "$DEST"
unzip -q "$XPI" -d "$DEST"
echo "Installed AdBlocker Ultimate into $DEST"

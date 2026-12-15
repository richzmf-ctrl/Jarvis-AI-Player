#!/usr/bin/env bash
# Produce app/engine for the ZMF Civilization Runtime (Windows home runtime): the same pruned engine
# bundle the iOS app embeds, plus the runtime entry point.
#   scripts/bundle-runtime.sh <output-dir>
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="${1:?output dir}"
bash scripts/bundle-ios.sh "$OUT"
cp runtime.js "$OUT/runtime.js"
echo "[bundle] runtime entry added"

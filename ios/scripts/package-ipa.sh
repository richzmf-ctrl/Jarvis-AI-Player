#!/usr/bin/env bash
# Packages a built .app into an IPA: Payload/ZMFMindCraft.app zipped.
#   package-ipa.sh <path/to/ZMFMindCraft.app> <output.ipa>
set -euo pipefail
APP=${1:?app path}; OUT=${2:?output ipa}
work=$(mktemp -d)
mkdir -p "$work/Payload"
ditto "$APP" "$work/Payload/$(basename "$APP")"
(cd "$work" && zip -qry -X "$(basename "$OUT")" Payload)
mkdir -p "$(dirname "$OUT")"
mv "$work/$(basename "$OUT")" "$OUT"
rm -rf "$work"
lipo -info "$APP/$(defaults read "$APP/Info" CFBundleExecutable)" || true
ls -la "$OUT"

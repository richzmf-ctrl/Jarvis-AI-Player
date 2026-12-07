#!/usr/bin/env bash
# Packages the compiled, unsigned arm64 JARVIS.app into a real IPA (Payload/JARVIS.app zipped).
# Signulous (or any re-signing service) signs it with your certificate during installation.
set -euo pipefail
APP=$(find build/device/Build/Products/Release-iphoneos -maxdepth 1 -name "*.app" -type d | head -1)
[ -n "$APP" ] || { echo "::error::JARVIS.app not found – build failed"; exit 1; }
rm -rf Payload dist && mkdir -p Payload dist
cp -R "$APP" Payload/
BIN="Payload/$(basename "$APP")/$(/usr/libexec/PlistBuddy -c 'Print :CFBundleExecutable' "Payload/$(basename "$APP")/Info.plist")"
echo "Executable: $BIN"
lipo -info "$BIN"
file "$BIN"
lipo -info "$BIN" | grep -q arm64 || { echo "::error::executable is not arm64"; exit 1; }
/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' -c 'Print :CFBundleShortVersionString' -c 'Print :MinimumOSVersion' "Payload/$(basename "$APP")/Info.plist"
IPA="dist/JARVIS-Minecraft-SMP-Studio-V0.1.0.ipa"
zip -qry "$IPA" Payload
unzip -l "$IPA" | tail -3
shasum -a 256 "$IPA" | tee dist/SHA256.txt
ls -la dist

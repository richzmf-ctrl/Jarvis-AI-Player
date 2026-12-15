#!/usr/bin/env bash
# Optional signing, driven entirely by GitHub Secrets (never committed):
#   IOS_CERTIFICATE_P12_BASE64, IOS_CERTIFICATE_PASSWORD, IOS_PROVISIONING_PROFILE_BASE64
# Re-signs the unsigned .app with the provided identity/profile and writes a signed IPA.
#   sign-ipa.sh <ZMFMindCraft.app> <signed.ipa>
set -euo pipefail
APP=${1:?app}; OUT=${2:?ipa}
: "${IOS_CERTIFICATE_P12_BASE64:?}"; : "${IOS_CERTIFICATE_PASSWORD:?}"; : "${IOS_PROVISIONING_PROFILE_BASE64:?}"
work=$(mktemp -d); KC="$work/zmf-signing.keychain-db"; KCPW=$(uuidgen)
trap 'security delete-keychain "$KC" >/dev/null 2>&1 || true; rm -rf "$work"' EXIT
echo "$IOS_CERTIFICATE_P12_BASE64" | base64 --decode > "$work/cert.p12"
echo "$IOS_PROVISIONING_PROFILE_BASE64" | base64 --decode > "$work/profile.mobileprovision"
security create-keychain -p "$KCPW" "$KC"
security set-keychain-settings -lut 1800 "$KC"
security unlock-keychain -p "$KCPW" "$KC"
security import "$work/cert.p12" -P "$IOS_CERTIFICATE_PASSWORD" -A -t cert -f pkcs12 -k "$KC"
security list-keychains -d user -s "$KC" $(security list-keychains -d user | tr -d '"')
security set-key-partition-list -S apple-tool:,apple: -k "$KCPW" "$KC" >/dev/null
IDENTITY=$(security find-identity -v -p codesigning "$KC" | awk -F'"' '/"/{print $2; exit}')
security cms -D -i "$work/profile.mobileprovision" > "$work/profile.plist"
/usr/libexec/PlistBuddy -x -c 'Print :Entitlements' "$work/profile.plist" > "$work/entitlements.plist"
SIGNED="$work/$(basename "$APP")"
ditto "$APP" "$SIGNED"
cp "$work/profile.mobileprovision" "$SIGNED/embedded.mobileprovision"
find "$SIGNED/Frameworks" -maxdepth 1 -name '*.framework' -print0 | while IFS= read -r -d '' fw; do
  codesign --force --sign "$IDENTITY" --keychain "$KC" --timestamp=none "$fw"
done
codesign --force --sign "$IDENTITY" --keychain "$KC" --entitlements "$work/entitlements.plist" --timestamp=none "$SIGNED"
codesign --verify --deep --strict "$SIGNED"
bash "$(dirname "$0")/package-ipa.sh" "$SIGNED" "$OUT"

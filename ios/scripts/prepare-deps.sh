#!/usr/bin/env bash
# Prepares ios/build/ for xcodegen + xcodebuild (macOS with Xcode):
#   1. nodejs-mobile v18.20.4 NodeMobile.xcframework (pinned SHA-256)
#   2. llama.cpp at the pinned commit, built for iOS device + simulator with Metal (upstream script)
#   3. the MindCraft Mobile engine bundle (engine/ must already have run `npm ci`)
# Steps can be run separately: prepare-deps.sh [node] [llama] [engine]
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); IOS=$(cd "$HERE/.." && pwd); ROOT=$(cd "$IOS/.." && pwd)
BUILD="$IOS/build"; mkdir -p "$BUILD"
NODE_MOBILE_VERSION=18.20.4
NODE_MOBILE_SHA256=8c5ca3a0d1e38de7f182a5642593e82593b820efd375a14b3ecafc4bcfee620e
LLAMA_COMMIT=9fcef8970319ed7464845275e9766191075c1154   # tag b13306
STEPS=("${@:-node llama engine}")
want() { [[ " ${STEPS[*]} " == *" $1 "* ]]; }

retry() { local n=0; until "$@"; do n=$((n+1)); [ $n -ge 4 ] && return 1; sleep $((2**n)); done; }

if want node && [ ! -d "$BUILD/NodeMobile.xcframework" ]; then
  echo "[deps] nodejs-mobile $NODE_MOBILE_VERSION"
  zip="$BUILD/nodejs-mobile-ios.zip"
  retry curl -fsSL -o "$zip" "https://github.com/nodejs-mobile/nodejs-mobile/releases/download/v$NODE_MOBILE_VERSION/nodejs-mobile-v$NODE_MOBILE_VERSION-ios.zip"
  echo "$NODE_MOBILE_SHA256  $zip" | shasum -a 256 -c -
  tmp=$(mktemp -d); unzip -q "$zip" -d "$tmp"
  mv "$tmp/NodeMobile.xcframework" "$BUILD/"
  rm -rf "$tmp" "$zip"
fi

if want llama && [ ! -d "$BUILD/llama.xcframework" ]; then
  echo "[deps] llama.cpp $LLAMA_COMMIT"
  src="$BUILD/llama.cpp"
  if [ ! -d "$src/.git" ]; then
    git init -q "$src"; git -C "$src" remote add origin https://github.com/ggml-org/llama.cpp.git
  fi
  retry git -C "$src" fetch -q --depth 1 origin "$LLAMA_COMMIT"
  git -C "$src" checkout -q --force FETCH_HEAD
  test "$(git -C "$src" rev-parse HEAD)" = "$LLAMA_COMMIT"
  # Upstream script; only the iOS slices. The xcframework is a dynamic framework with Metal embedded.
  (cd "$src" && GGML_METAL_EMBED_LIBRARY=ON ./build-xcframework.sh ios-sim ios-device)
  mv "$src/build-apple/llama.xcframework" "$BUILD/"
fi

if want engine; then
  echo "[deps] engine bundle"
  bash "$ROOT/engine/scripts/bundle-ios.sh" "$BUILD/nodejs-project"
  du -sh "$BUILD/nodejs-project"
fi
ls -la "$BUILD"

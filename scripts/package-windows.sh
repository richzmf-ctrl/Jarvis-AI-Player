#!/usr/bin/env bash
# Packages the Windows release from launcher-windows/build/app-image (run `./gradlew build :launcher-windows:stageApp` first).
# Works in GitHub Actions (Git Bash on windows-latest) and on Linux with NSIS installed.
#   BUNDLE_JRE=1  : jlink a Java runtime into app-image/runtime using $JAVA_HOME (on Windows this yields a Windows runtime)
#   MAKENSIS      : path to makensis (default: makensis on PATH)
set -euo pipefail
cd "$(dirname "$0")/.."
VERSION=$(grep '^marvel_version=' gradle.properties | cut -d= -f2)
STAGE="launcher-windows/build/app-image"
DIST="dist"
NAME="Minecraft-Marvel-AI-V${VERSION}-Windows-x64"
MAKENSIS="${MAKENSIS:-makensis}"
PY="${PYTHON:-$(command -v python3 || command -v python)}"
winpath() { if command -v cygpath >/dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi; }

[ -f "$STAGE/app/marvel-ai-launcher.jar" ] || { echo "Run ./gradlew build :launcher-windows:stageApp first" >&2; exit 1; }
rm -rf "$DIST" && mkdir -p "$DIST"

if [ "${BUNDLE_JRE:-0}" = "1" ]; then
  rm -rf "$STAGE/runtime"
  "$JAVA_HOME/bin/jlink" --add-modules java.base,java.desktop,java.net.http,java.management,jdk.management,java.sql,java.naming,jdk.charsets,jdk.zipfs,jdk.crypto.ec,jdk.accessibility \
    --strip-debug --no-header-files --no-man-pages --compress zip-6 --output "$STAGE/runtime"
  "$STAGE/runtime/bin/java" -jar "$STAGE/app/marvel-ai-launcher.jar" --self-test
fi

# 1. Application exe (native stub that starts the bundled runtime)
( cd installer && "$MAKENSIS" -V2 -DVERSION="$VERSION" "-DOUTFILE=$(winpath "$PWD/../$STAGE/Minecraft Marvel AI.exe")" launcher-stub.nsi )

# 2. Installer
ABS_STAGE="$(cd "$STAGE" && pwd)"
( cd installer && "$MAKENSIS" -V2 -DVERSION="$VERSION" "-DSTAGE=$(winpath "$ABS_STAGE")" "-DOUTFILE=$(winpath "$PWD/../$DIST/$NAME-Setup.exe")" setup.nsi )

# 3. Portable zip (portable.txt keeps launcher data next to the exe)
"$PY" - "$STAGE" "$DIST/$NAME-Portable.zip" "$NAME-Portable" <<'PY'
import os, sys, zipfile
src, out, root = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    for d, _, files in os.walk(src):
        for f in files:
            p = os.path.join(d, f)
            z.write(p, os.path.join(root, os.path.relpath(p, src)))
    z.writestr(root + "/portable.txt", "Portable mode: launcher data is stored in the data folder next to the exe.\r\n")
PY

# 4. Runtime jar and documents
cp "$STAGE"/mods/ZMF-Marvel-Runtime-*.jar "$DIST/ZMF-Marvel-Runtime-V${VERSION}.jar"
cp README.md CHANGELOG.md "$DIST/"
cp docs/INSTALLATION.md docs/COMPATIBILITY.md docs/AI-SMP-GUIDE.md docs/POWER-GUIDE.md docs/PERFORMANCE-GUIDE.md docs/TEST-REPORT.md docs/LICENSES.md "$DIST/"

# 5. Checksums
( cd "$DIST" && sha256sum -- *.exe *.zip *.jar *.md > SHA256SUMS.txt && cat SHA256SUMS.txt )

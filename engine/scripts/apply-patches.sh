#!/usr/bin/env bash
# Apply MindCraft's upstream dependency patches (MIT, mindcraft-bots/mindcraft/patches) to node_modules.
# mineflayer+4.39.0-zmf264.patch is MindCraft's mineflayer patch rebased onto the pinned 26.4 mineflayer fork.
set -euo pipefail
cd "$(dirname "$0")/.."
for p in patches/*.patch; do
  if patch -p1 -l -N --dry-run -s < "$p" >/dev/null 2>&1; then
    patch -p1 -l -N -s --no-backup-if-mismatch < "$p"; echo "[patch] applied $p"
  elif patch -p1 -l -R --dry-run -s < "$p" >/dev/null 2>&1; then
    echo "[patch] already applied $p"
  else
    echo "[patch] FAILED $p"; exit 1
  fi
done

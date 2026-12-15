#!/usr/bin/env bash
# Fetch the pinned Minecraft 26.4 compatibility packages (compat/pins.json) with git,
# verify the exact commit, and pack each into vendor/<name>.tgz for npm to install.
set -euo pipefail
cd "$(dirname "$0")/.."
ENGINE_DIR="$PWD"
WORK="${VENDOR_WORK_DIR:-$ENGINE_DIR/.vendor-src}"
mkdir -p "$WORK" vendor
node -e '
const p=require("./compat/pins.json").packages
for (const [n,v] of Object.entries(p)) console.log(n, v.repo, v.sha)
' | while read -r name repo sha; do
  out="vendor/$name.tgz"
  stamp="vendor/$name.sha"
  if [ -f "$out" ] && [ "$(cat "$stamp" 2>/dev/null)" = "$sha" ]; then echo "[vendor] $name up to date"; continue; fi
  dir="$WORK/$name"
  rm -rf "$dir"; mkdir -p "$dir"
  git -C "$dir" init -q
  git -C "$dir" remote add origin "$repo"
  for i in 1 2 3 4; do git -C "$dir" fetch -q --depth 1 origin "$sha" && break || { echo "[vendor] retry $i $name"; sleep $((i*2)); }; done
  git -C "$dir" checkout -q FETCH_HEAD
  got="$(git -C "$dir" rev-parse HEAD)"
  [ "$got" = "$sha" ] || { echo "[vendor] SHA mismatch for $name: $got != $sha"; exit 1; }
  # Drop dev-only fields so npm pack does not run lifecycle scripts that need devDependencies.
  node -e '
    const fs=require("fs"); const f=process.argv[1]; const j=JSON.parse(fs.readFileSync(f));
    delete j.scripts; delete j.devDependencies; delete j.overrides
    fs.writeFileSync(f, JSON.stringify(j,null,2))' "$dir/package.json"
  tgz="$(cd "$dir" && npm pack --silent --ignore-scripts | tail -1)"
  mv "$dir/$tgz" "$out"
  echo "$sha" > "$stamp"
  echo "[vendor] $name @ $sha -> $out"
done

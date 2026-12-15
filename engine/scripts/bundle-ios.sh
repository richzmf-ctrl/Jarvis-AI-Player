#!/usr/bin/env bash
# Produce the nodejs-project folder that the iOS app embeds and starts with nodejs-mobile.
#   scripts/bundle-ios.sh <output-dir>
# Requires `npm ci` (or install) to have run in engine/ first, so patches are applied.
# Prunes everything the app does not need at runtime: dev packages, Bedrock data, and every
# Java minecraft-data version except the kept list (the 26.4 target plus two recent upstream ones).
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="${1:?output dir}"
KEEP_VERSIONS="${ZMF_KEEP_VERSIONS:-26.4 26.1 1.21.11}"
rm -rf "$OUT"; mkdir -p "$OUT"
cp -R main.js package.json package-lock.json src mindcraft compat "$OUT/"
# One Block Earth content (ages, wardrobe, currencies, phases, farms, harvest facts, Earth blueprints):
# the engine finds it at <nodejs-project>/content.
cp -R ../content "$OUT/content"
cp -R node_modules "$OUT/node_modules"
( cd "$OUT" && npm prune --omit=dev --no-audit --no-fund --ignore-scripts >/dev/null 2>&1 || true )
NM="$OUT/node_modules"
rm -rf "$NM/typescript" "$NM/@types" "$NM/rxjs" "$NM/mocha" "$NM/.bin" "$NM/.package-lock.json"
MD="$NM/minecraft-data/minecraft-data/data"
find "$MD/bedrock" -mindepth 1 -maxdepth 1 ! -name common -exec rm -rf {} +
# Keep the kept versions' own dataPaths entries and every directory those entries point to.
NEEDED="$(node -e '
const fs=require("fs"); const f=process.argv[1]; const keep=process.argv[2].split(" ");
const dp=JSON.parse(fs.readFileSync(f)); const out={pc:{},bedrock:{}}; const dirs=new Set(["common","latest"]);
for (const v of keep) { if (!dp.pc[v]) throw new Error("minecraft-data has no "+v); out.pc[v]=dp.pc[v]; for (const p of Object.values(dp.pc[v])) dirs.add(p.split("/")[1]) }
fs.writeFileSync(f, JSON.stringify(out,null,2)); console.log([...dirs].join(" "))' "$MD/dataPaths.json" "$KEEP_VERSIONS")"
for d in "$MD/pc"/*; do
  v="$(basename "$d")"
  case " $NEEDED " in *" $v "*) ;; *) rm -rf "$d" ;; esac
done
echo "[bundle] minecraft-data java dirs kept: $NEEDED"
( cd "$NM/minecraft-data" && node bin/generate_data.js )
# Documentation, tests and type declarations are not needed on device.
find "$NM" -type d \( -name test -o -name tests -o -name docs -o -name doc -o -name examples -o -name example -o -name .github \) -prune -exec rm -rf {} + 2>/dev/null || true
find "$NM" -type f \( -name '*.md' -o -name '*.ts' -o -name '*.map' -o -name '*.markdown' \) ! -name 'LICENSE*' -delete 2>/dev/null || true
# Third-party license notices travel with the app.
node -e '
const fs=require("fs"),path=require("path"); const nm=process.argv[1]; const out=[];
function walk(d){ for (const n of fs.readdirSync(d)) { if (n.startsWith(".")) continue; const p=path.join(d,n);
  if (n.startsWith("@")) { walk(p); continue }
  const pj=path.join(p,"package.json"); if (!fs.existsSync(pj)) continue; const j=JSON.parse(fs.readFileSync(pj));
  const lic=fs.readdirSync(p).find(f=>/^licen[sc]e/i.test(f)); out.push(`## ${j.name}@${j.version} — ${j.license||"see file"}\n${lic?fs.readFileSync(path.join(p,lic),"utf8"):"(no license file shipped)"}\n`)
  if (fs.existsSync(path.join(p,"node_modules"))) walk(path.join(p,"node_modules")) } }
walk(nm); fs.writeFileSync(process.argv[2], "# Third-party JavaScript packages in MindCraft Mobile\n\n"+out.join("\n"))' "$NM" "$OUT/THIRD_PARTY_NOTICES.md"
du -sh "$OUT" | awk '{print "[bundle] nodejs-project size: "$1}'

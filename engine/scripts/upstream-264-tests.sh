#!/usr/bin/env bash
# Runs the Minecraft 26.4 protocol and gameplay suites that ship with the pinned upstream forks,
# against the exact package versions the engine installs (engine/node_modules via NODE_PATH).
#   scripts/upstream-264-tests.sh [report.json]
# Network: github.com only. The packet suite runs in offline mode (no Mojang/Microsoft services).
set -uo pipefail
cd "$(dirname "$0")/.."
ENGINE=$(pwd); REPORT=${1:-$ENGINE/build/upstream-264-report.json}
mkdir -p "$(dirname "$REPORT")"
WORK=$(mktemp -d); trap 'rm -rf "$WORK"' EXIT
pin() { node -e "const p=require('./compat/pins.json').packages['$1'];console.log(p.repo+' '+p.sha)"; }
fetch() {
  local name=$1; read -r repo sha < <(pin "$name")
  git init -q "$WORK/$name"; git -C "$WORK/$name" remote add origin "$repo"
  for i in 1 2 3 4; do git -C "$WORK/$name" fetch -q --depth 1 origin "$sha" && break; sleep $((2**i)); done
  git -C "$WORK/$name" checkout -q FETCH_HEAD
  echo "$sha"
}
NMP_SHA=$(fetch minecraft-protocol); MF_SHA=$(fetch mineflayer)
MOCHA="$ENGINE/node_modules/mocha/bin/mocha.js"
# Test-only helpers the upstream suites require (their devDependencies), kept out of the engine.
npm install --prefix "$WORK/testdeps" --no-audit --no-fund --no-save power-assert@1.6.1 >/dev/null
export NODE_PATH="$ENGINE/node_modules:$WORK/testdeps/node_modules"
results=()
run() { # name dir env... -- args...
  local name=$1 dir=$2; shift 2
  local envs=()
  while [ $# -gt 0 ] && [ "$1" != "--" ]; do envs+=("$1"); shift; done
  shift
  local out="$WORK/$name.json"
  (cd "$dir" && env "${envs[@]}" node "$MOCHA" --reporter json --exit "$@" > "$out" 2> "$WORK/$name.err")
  local code=$?
  node -e "
    const fs=require('fs'); let r={stats:{}}; try{r=JSON.parse(fs.readFileSync('$out','utf8'))}catch{}
    const s=r.stats||{}; console.log(JSON.stringify({suite:'$name',passes:s.passes??0,failures:s.failures??0,pending:s.pending??0,exit:$code,
      failed:(r.failures||[]).map(f=>f.fullTitle).slice(0,50)}))" >> "$WORK/results.jsonl"
  tail -n 1 "$WORK/results.jsonl"
}
run nmp-264-reference "$WORK/minecraft-protocol" MC_PACKET_OFFLINE=1 -- test/java264ReferenceTest.js test/native264Test.js
run nmp-264-packets "$WORK/minecraft-protocol" MC_PACKET_OFFLINE=1 -- test/packetTest.js -g 26.4
run mineflayer-264-gameplay "$WORK/mineflayer" -- test/gameplay26Test.js
node -e "
  const fs=require('fs'); const lines=fs.readFileSync('$WORK/results.jsonl','utf8').trim().split('\n').map(JSON.parse);
  const rep={generatedAt:new Date().toISOString(),node:process.version,execArgv:process.execArgv,nodeOptions:process.env.NODE_OPTIONS||'',
    pins:{'minecraft-protocol':'$NMP_SHA',mineflayer:'$MF_SHA'},suites:lines,ok:lines.every(l=>l.failures===0&&l.passes>0)};
  fs.writeFileSync('$REPORT',JSON.stringify(rep,null,2)); console.log('report:',  '$REPORT', 'ok=', rep.ok); process.exit(rep.ok?0:1)"

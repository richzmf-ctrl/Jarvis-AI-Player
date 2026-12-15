#!/usr/bin/env bash
# Builds the zmf_llm shim against a host llama.cpp build and runs grammar-constrained
# generation on a tiny random-weight model with the engine's real decision grammar.
# Usage: run.sh <llama.cpp source dir> <llama.cpp host build dir>
set -euo pipefail
LSRC=$1; LBUILD=$2
HERE=$(cd "$(dirname "$0")" && pwd); ROOT=$(cd "$HERE/../../.." && pwd)
OUT=${TMPDIR:-/tmp}/zmf-llm-test; mkdir -p "$OUT"
python3 -I "$HERE/mktiny.py" "$LSRC/gguf-py" "$LSRC/models/ggml-vocab-llama-bpe.gguf" "$OUT/tiny-chatml.gguf" 0
python3 -I "$HERE/mktiny.py" "$LSRC/gguf-py" "$LSRC/models/ggml-vocab-llama-bpe.gguf" "$OUT/tiny-tmpl.gguf" 1
LIBDIR=$(dirname "$(find "$LBUILD" -name 'libllama.*' | head -1)")
cc -O2 -std=c11 -I"$LSRC/include" -I"$LSRC/ggml/include" -I"$ROOT/ios/ZMFMindCraft/AI/CShim" \
  "$HERE/drv.c" "$ROOT/ios/ZMFMindCraft/AI/CShim/zmf_llm.c" -L"$LIBDIR" -lllama -lggml -lggml-base \
  -Wl,-rpath,"$LIBDIR" -o "$OUT/drv"
(cd "$ROOT/engine" && node -e "import('./src/agent/grammar.js').then(g=>require('fs').writeFileSync('$OUT/decision.gbnf', g.buildDecisionGrammar({allow:a=>a.requires!=='pvp'})))")
"$OUT/drv" "$OUT/tiny-chatml.gguf" "$OUT/decision.gbnf" 2>/dev/null > "$OUT/a.out"
"$OUT/drv" "$OUT/tiny-tmpl.gguf" "$OUT/decision.gbnf" 2>/dev/null > "$OUT/b.out"
cd "$ROOT/engine" && node -e "
const fs=require('fs');
Promise.all([import('./src/agent/grammar.js'),import('./src/agent/skillRegistry.js')]).then(([g,s])=>{
  let ok=0, bad=0;
  for (const f of ['a.out','b.out']) {
    const t=fs.readFileSync('$OUT/'+f,'utf8');
    if (!/bad grammar status=-4/.test(t)) { console.error('invalid grammar not rejected'); bad++ }
    for (const m of t.matchAll(/TEXT<<([\s\S]*?)>>\n/g)) {
      const d=g.parseDecision(m[1]); const v=d&&s.validateAction(d.action,{pvp:false});
      if (v && !v.error) ok++; else { bad++; console.error('FAILED:', m[1]) }
    }
  }
  console.log('llm shim: '+ok+' valid decisions, '+bad+' failures');
  process.exit(bad || ok < 6 ? 1 : 0);
})"

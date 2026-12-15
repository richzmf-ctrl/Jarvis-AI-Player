#!/usr/bin/env bash
# Writes the build & compatibility report (Markdown) from what this CI run actually produced.
#   build-report.sh <out.md>   env: IPA, XCRESULT, UPSTREAM_JSON, ENGINE_TESTS_LOG, SIGNED
set -uo pipefail
OUT=${1:?out}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
{
  echo "# ZMF MindCraft V0.2.0 — build & compatibility report"
  echo
  echo "- Commit: \`${GITHUB_SHA:-$(git -C "$ROOT" rev-parse HEAD)}\`"
  echo "- Run: ${GITHUB_SERVER_URL:-}/${GITHUB_REPOSITORY:-}/actions/runs/${GITHUB_RUN_ID:-local}"
  echo "- Date: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "- Xcode: $(xcodebuild -version 2>/dev/null | tr '\n' ' ')"
  echo "- Runner: $(sw_vers -productName 2>/dev/null) $(sw_vers -productVersion 2>/dev/null) $(uname -m)"
  echo
  echo "## Artifact"
  if [ -n "${IPA:-}" ] && [ -f "$IPA" ]; then
    echo "- \`$(basename "$IPA")\` — $(du -h "$IPA" | cut -f1), SHA-256 \`$(shasum -a 256 "$IPA" | cut -d' ' -f1)\`"
    echo "- Signed: ${SIGNED:-no (unsigned; sign with your own identity before installing)}"
    tmp=$(mktemp -d); unzip -q "$IPA" -d "$tmp"; app=$(ls -d "$tmp"/Payload/*.app | head -1)
    exe="$app/$(/usr/libexec/PlistBuddy -c 'Print :CFBundleExecutable' "$app/Info.plist")"
    echo "- Executable architectures: $(lipo -archs "$exe" 2>/dev/null)"
    echo "- Embedded frameworks: $(ls "$app/Frameworks" 2>/dev/null | tr '\n' ' ')"
    echo "- Engine bundle: $(du -sh "$app/nodejs-project" 2>/dev/null | cut -f1)"
    echo "- MinimumOSVersion: $(/usr/libexec/PlistBuddy -c 'Print :MinimumOSVersion' "$app/Info.plist" 2>/dev/null)"
    rm -rf "$tmp"
  else
    echo "- No IPA was produced in this run."
  fi
  echo
  echo "## Minecraft 26.4 protocol evidence (upstream suites, pinned forks)"
  if [ -n "${UPSTREAM_JSON:-}" ] && [ -f "$UPSTREAM_JSON" ]; then
    node -e "const r=require('$UPSTREAM_JSON');console.log('Node '+r.node+' '+(r.nodeOptions||''));for(const s of r.suites)console.log('- '+s.suite+': '+s.passes+' passed, '+s.failures+' failed'+(s.failed.length?' ('+s.failed.join('; ')+')':''))"
  else echo "- Not run in this job (see the engine job's report)."; fi
  echo
  echo "## iOS tests (simulator)"
  if [ -n "${XCRESULT:-}" ] && [ -d "$XCRESULT" ]; then
    xcrun xcresulttool get test-results summary --path "$XCRESULT" 2>/dev/null | node -e "
      let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{try{const s=JSON.parse(d);console.log('- Result: '+s.result+' — '+s.passedTests+' passed, '+s.failedTests+' failed, '+s.skippedTests+' skipped');for(const f of s.testFailures||[])console.log('  - FAILED '+f.testName+': '+(f.failureText||'').slice(0,300))}catch(e){console.log('- (could not parse xcresult summary)')}})"
    echo "- These ran in the iOS Simulator on a CI Mac, not on a physical iPhone."
  else echo "- Not available."; fi
  echo
  echo "## Not verified by this build"
  echo "- Physical-device install, launch, Metal inference speed and five-player performance (no device in CI)."
  echo "- Microsoft sign-in and online-mode login to a real server (requires the user's accounts)."
  echo "- Live play on a public 26.4 server."
} > "$OUT"
cat "$OUT"

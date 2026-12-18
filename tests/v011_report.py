#!/usr/bin/env python3
"""Builds TEST-REPORT.md for V0.1.1 from recorded results only.

usage: v011_report.py <junit-xml-dir> <results-v010.json> <results-v011.json> <out.md>
                     [results-v012.json] [results-multiverse.json] [multiverse-junit-dir]

* JUnit XML: engine unit tests executed in this CI run.
* results-v010.json: the V0.1.0 LivingPlayer suite (`runAutotest`) re-run on Minecraft 26.4.1.
* results-v011.json: the V0.1.1 suite (`runAutotest011`): AI SMP, powers, progression, universe.
Both in-game files were recorded headlessly on a Linux desktop JVM (Xvfb + Mesa llvmpipe), not on an iPhone.
Device-specific tests are reported as NOT RUN. Nothing is marked PASS without a recorded result.
"""
import datetime, glob, json, os, re, sys
import xml.etree.ElementTree as ET

junit_dir, v010_path, v011_path, out = sys.argv[1:5]
v012_path = sys.argv[5] if len(sys.argv) > 5 else ""
mv_path = sys.argv[6] if len(sys.argv) > 6 else ""
mv_junit = sys.argv[7] if len(sys.argv) > 7 else ""


def load(path):
    if os.path.isfile(path):
        with open(path, encoding="utf-8") as fh:
            return json.load(fh)
    return None


cases = []
for f in sorted(glob.glob(os.path.join(junit_dir, "TEST-*.xml"))) + (sorted(glob.glob(os.path.join(mv_junit, "TEST-*.xml"))) if mv_junit else []):
    for tc in ET.parse(f).getroot().iter("testcase"):
        st = "PASS"
        for tag in ("failure", "error"):
            if tc.find(tag) is not None:
                st = "FAIL"
        if tc.find("skipped") is not None:
            st = "SKIPPED"
        cases.append({"class": tc.get("classname", "").split(".")[-1], "name": tc.get("name", ""), "status": st})

v010, v011 = load(v010_path), load(v011_path)
r010 = {r["id"]: r for r in (v010 or {}).get("results", [])}
r011 = {r["id"]: r for r in (v011 or {}).get("results", [])}
powers = (r011.get("V10") or {}).get("powers", {})
smp = (r011.get("V13") or {}).get("smpEvidence", {})


def g10(*ids):
    rs = [r010[i]["result"] for i in ids if i in r010]
    return None if not rs else ("PASS" if all(x == "PASS" for x in rs) else "FAIL")


def g11(*ids):
    rs = [r011[i]["result"] for i in ids if i in r011]
    return None if not rs else ("PASS" if all(x == "PASS" for x in rs) else "FAIL")


def smp_item(n):
    """V13 records one evidence line per SMP behaviour, keyed '<acceptance number> <text>', when it was observed."""
    hit = [v for k, v in smp.items() if k.split(" ")[0] == str(n)]
    if hit:
        return "PASS", hit[0]
    return ("FAIL" if "V13" in r011 else None), "not observed before the V13 timeout"


def pw(*ids):
    rs = [powers.get(i, "") for i in ids]
    if not any(rs):
        return None
    return "PASS" if all(x.startswith("PASS") for x in rs) else "FAIL"


def comb(*vals):
    vals = [v for v in vals if v]
    if not vals:
        return "NOT RUN"
    return "FAIL" if "FAIL" in vals else "PASS"


def ev(step, key, limit=160):
    v = (r011.get(step) or {}).get(key)
    return "" if v is None else str(v)[:limit]


DESKTOP = " (Linux desktop JVM; iPhone NOT RUN)"
damage_ids = ["repulsor", "fire", "ice", "water", "chaos_magic", "unibeam", "energy_pulse", "lightning", "life_drain"]
flight_ids = ["flight", "cosmic_flight", "magic_flight"]

rows = [
    (1, "Minecraft Java 26.4 launches", "V0.1.0 suite T01 on Minecraft 26.4.1 with Fabric and the ZMF runtime.", comb(g10("T01")) + DESKTOP),
    (2, "The launcher can create an integrated AI SMP", "V02: Create AI SMP request through the same network op the menu sends.", comb(g11("V02"))),
    (3, "Five independent AI players exist simultaneously", "V02: " + ev("V02", "characters"), comb(g11("V02"))),
]
for n, title in [(4, "AI players maintain independent inventories"), (5, "AI players independently choose objectives"),
                 (6, "AI players gather resources"), (7, "AI players craft tools"), (8, "AI players find food"),
                 (9, "AI players build shelters"), (10, "AI players fight hostile mobs"), (11, "AI players recover from failed tasks")]:
    st, txt = smp_item(n)
    rows.append((n, title, "V13: " + txt[:180], st or "NOT RUN"))
rows += [
    (12, "AI players communicate through chat", "V03: every AI answered with its real state; an order was validated (" + ev("V03", "ironManOrder") + ").", comb(g11("V03"))),
    (13, "Custom character profiles function", "V01 (validate, save, reload) and V17 (the created character joins a new SMP).", comb(g11("V01", "V17"))),
    (14, "Relationships persist", "V16: relationship values identical after closing and reopening the world.", comb(g11("V16"))),
    (15, "Autonomous user control works", "V0.1.0 suite T03/T04/T06 (AI drives the user's player).", comb(g10("T03", "T04", "T06"))),
    (16, "Manual takeover immediately works", "V0.1.0 suite T06: AI paused on a real key press.", comb(g10("T06")) + DESKTOP),
    (17, "All eleven presets are selectable", "V04 (ten presets) and V09 (God Emperor Doom after the mode is confirmed).", comb(g11("V04", "V09"))),
    (18, "Character switching preserves progression", "V04: Power Cores and unlocks unchanged across switches.", comb(g11("V04"))),
    (19, "RealitySKIN detects actual armor", "V05: armor equipped by the test is read back from the real slots.", comb(g11("V05"))),
    (20, "Power Cores can be earned through sacrifices", "V06.", comb(g11("V06"))),
    (21, "Sacrificed items are removed correctly", "V06: items removed; a replayed request is rejected.", comb(g11("V06"))),
    (22, "XP conversion correctly deducts experience", "V07.", comb(g11("V07"))),
    (23, "Power unlocks persist", "V08 (written to the universe save) and V16 (restored after reopen).", comb(g11("V08", "V16"))),
    (24, "Implemented powers function without vanilla items", "V10: inventory emptied, all 30 powers activated one by one.", comb(g11("V10"))),
    (25, "Flight changes actual gameplay", "V10: mayfly ability and flying speed set by the server.", comb(pw(*flight_ids))),
    (26, "Energy attacks cause actual supported damage", "V10: target health lost for every damaging power.", comb(pw(*damage_ids))),
    (27, "Cinematic effects synchronize with successful power activation", "V06 (sacrifice cinematic) and V10 (every activation emitted particles).", comb(g11("V06", "V10"))),
    (28, "God Emperor Mode unlocks all implemented compatible powers", "V09: needs confirmation; then every power is unlocked.", comb(g11("V09"))),
    (29, "Power Fusion handles incompatible abilities safely", "V10 power_fusion: " + powers.get("power_fusion", "")[:150], comb(pw("power_fusion"))),
    (30, "Universe History records actual events", "V14: " + ev("V14", "types"), comb(g11("V14"))),
    (31, "Character Collection records persist", "V15: " + ev("V15", "collection"), comb(g11("V15"))),
    (32, "Closing and reopening the universe restores AI state", "V16: world closed with the real save flow and reopened.", comb(g11("V16"))),
    (33, "Performance settings change actual workloads", "V12: " + ev("V12", "measured", 220), comb(g11("V12"), g10("T10"))),
    (34, "Existing supported multiplayer functionality remains available", "Needs a dedicated server and a second client. Admin/permission separation is in the code but was not exercised.", "NOT RUN"),
    (35, "GitHub Actions generates downloadable build artifacts", "This report is an artifact of the workflow run; the release job attaches the IPA only if the iOS job succeeded.", "SEE CI"),
]

now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
L = ["# Minecraft: Marvel AI V0.1.2 — Multiverse — Test Report", "",
     f"Generated {now}. Every PASS below comes from a recorded result; nothing is assumed.", "",
     "## Where the tests ran", "",
     f"* In-game suites: {(v011 or {}).get('renderer', 'not recorded')}. Minecraft {(v011 or {}).get('minecraft', '?')}, world seed {(v011 or {}).get('seed', '?')}.",
     "* **No test was performed on an iPhone or iPad.** Installing the IPA, launching on iOS, touch controls, JIT, frame rate, memory and battery on a device are NOT RUN.",
     "* Unit tests: run by this CI job (JUnit).", "",
     "## Acceptance tests (assignment §31)", "", "| # | Test | Evidence | Result |", "|---|---|---|---|"]
for n, t, e, s in rows:
    L.append(f"| {n} | {t} | {e.replace('|', '/')} | **{s}** |")
counts = {}
for *_, s in rows:
    counts[s.split(" ")[0]] = counts.get(s.split(" ")[0], 0) + 1
L += ["", "Totals: " + ", ".join(f"{k} {v}" for k, v in sorted(counts.items())), ""]
reg = [r for r in (v010 or {}).get("results", []) if r["result"] != "PASS"]
if reg:
    L += ["**Regression failures in the V0.1.0 LivingPlayer suite** (the AI driving *your* player, re-run on 26.4.1). These are not part of the §31 list above, but they are real failures of this build:", ""]
    for r in reg:
        last = (r.get("finalStatus") or (r.get("activity") or [""])[0])
        L.append(f"* {r['id']} {r['name']}: FAIL after {r.get('seconds', 0):.0f}s ({str(last)[:160]})")
    L.append("")

L += ["## The 30 powers, tested one by one (V10)", "",
      "Each power was activated by the server with an empty inventory. The check is what happened in the game: health lost by a zombie, the push or lift distance, attribute values, damage reduction, abilities or effects. Status: implemented = works as described; partial = works with the stated limitation (see POWER-GUIDE.md).", "",
      "| Power | Status | Result |", "|---|---|---|"]
for pid, res in powers.items():
    m = re.search(r"status (\w+)", res)
    L.append(f"| {pid} | {m.group(1) if m else '?'} | {res.split(' | status')[0].replace('|', '/')} |")
if not powers:
    L.append("| (no V10 results recorded) | | |")
L.append("")

L += ["## V0.1.1 in-game steps", "", "| Step | Acceptance | Name | Result | Time |", "|---|---|---|---|---|"]
for r in (v011 or {}).get("results", []):
    L.append(f"| {r['id']} | {r['acceptance']} | {r['name']} | **{r['result']}** | {r.get('seconds', 0):.0f}s |")
L += ["", "## V0.1.0 LivingPlayer suite on Minecraft 26.4.1 (regression)", "", "| Step | Name | Result | Time |", "|---|---|---|---|"]
for r in (v010 or {}).get("results", []):
    L.append(f"| {r['id']} | {r['name']} | **{r['result']}** | {r.get('seconds', 0):.0f}s |")
v012, mv = load(v012_path) if v012_path else None, load(mv_path) if mv_path else None
SKIP_KEYS = {"id", "name", "acceptance", "result", "seconds"}
for title, data in (("V0.1.2 AI progression, heroes and villains (runAutotest012)", v012), ("ZMF Multiverse addon (runMultiverseTest)", mv)):
    L += ["", "## " + title, ""]
    if not data:
        L.append("No recorded results were included in this build: NOT RUN.")
        continue
    L += [f"Recorded on {data.get('renderer') or data.get('machine', '?')}, Minecraft {data.get('minecraft', '?')}, seed {data.get('seed', '?')}.", "",
          "| Step | Name | Result | Time | Evidence |", "|---|---|---|---|---|"]
    for r in data.get("results", []):
        evd = "; ".join(f"{k}: {v}" for k, v in r.items() if k not in SKIP_KEYS and not isinstance(v, (dict, list)))
        L.append(f"| {r['id']} | {r['name']} | **{r['result']}** | {r.get('seconds', 0):.0f}s | {evd[:600].replace('|', '/')} |")
fails = [c for c in cases if c["status"] == "FAIL"]
L += ["", "## Unit tests", "", f"{len(cases)} executed, {len(cases) - len(fails)} passed, {len(fails)} failed."]
for c in fails:
    L.append(f"* FAIL {c['class']}.{c['name']}")
L += ["", "## Not measured", "",
      "Memory use, frame rate and simulation performance on supported iPhone hardware were not measured: no device was available. "
      "The desktop runs use a software renderer, so their frame rates say nothing about an iPhone.", ""]
os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
with open(out, "w", encoding="utf-8") as fh:
    fh.write("\n".join(L))
print("wrote", out, counts)

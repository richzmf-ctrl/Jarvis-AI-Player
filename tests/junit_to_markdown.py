#!/usr/bin/env python3
"""Builds TEST-REPORT.md from real results only.

usage: junit_to_markdown.py <junit-xml-dir> <in-game-results.json> <out.md>

* JUnit XML: engine tests executed in this CI run (against the official 26.4 client data).
* in-game results.json: the headless in-game acceptance run recorded with
  `xvfb-run ./gradlew :minecraft-ai-mod:runAutotest` (see tests/in-game/README.md).
* Device-specific acceptance tests are reported as NOT RUN unless evidence exists.
"""
import json, os, sys, glob, datetime
import xml.etree.ElementTree as ET

junit_dir, ingame_path, out = sys.argv[1], sys.argv[2], sys.argv[3]

cases = []
for f in sorted(glob.glob(os.path.join(junit_dir, "TEST-*.xml"))):
    root = ET.parse(f).getroot()
    for tc in root.iter("testcase"):
        status = "PASS"
        msg = ""
        for tag in ("failure", "error"):
            el = tc.find(tag)
            if el is not None:
                status, msg = "FAIL", (el.get("message") or "")[:200]
        if tc.find("skipped") is not None:
            status = "SKIPPED"
        cases.append({"class": tc.get("classname", "").split(".")[-1], "name": tc.get("name", ""),
                      "time": float(tc.get("time", "0") or 0), "status": status, "msg": msg})

ingame = None
if os.path.isfile(ingame_path):
    with open(ingame_path, encoding="utf-8") as fh:
        ingame = json.load(fh)
ig = {r["id"]: r for r in (ingame or {}).get("results", [])}

def unit(*needles):
    hits = [c for c in cases if any(n.lower() in c["name"].lower() for n in needles)]
    if not hits:
        return None
    return "PASS" if all(c["status"] == "PASS" for c in hits) else "FAIL"

def game(*ids):
    rs = [ig[i] for i in ids if i in ig]
    if not rs:
        return None
    return "PASS" if all(r["result"] == "PASS" for r in rs) else "FAIL"

def combine(*vals):
    vals = [v for v in vals if v]
    if not vals:
        return "NOT RUN"
    return "FAIL" if "FAIL" in vals else "PASS"

ci = os.environ.get("GITHUB_ACTIONS") == "true"
run_url = ""
if ci:
    run_url = f"{os.environ.get('GITHUB_SERVER_URL')}/{os.environ.get('GITHUB_REPOSITORY')}/actions/runs/{os.environ.get('GITHUB_RUN_ID')}"

DEVICE = "NOT RUN - requires an iPhone/iPad; not performed"
matrix = [
    (1, "The launcher builds successfully", "Built by the `ios` job of the same workflow run (macOS runner, Xcode). If that job fails, no IPA is attached to the release.", "SEE CI"),
    (2, "The IPA can be installed using supported signing procedures", "Needs a physical device and the user's signing method (AltStore/SideStore/TrollStore).", DEVICE),
    (3, "Minecraft Java Edition launches", "Desktop: Minecraft 26.4 + Fabric + this mod launched headlessly (in-game T01). iPhone: not verified.", combine(game("T01")) + " (desktop Linux only); iPhone NOT RUN"),
    (4, "Manual gameplay remains functional", "In-game T05: real X11 key input moves the player with the mod installed.", combine(game("T05")) + " (desktop Linux only); iPhone NOT RUN"),
    (5, "The AI can assume and release player control", "In-game T06 (assume, takeover, resume, emergency stop).", combine(game("T06"))),
    (6, "The AI can collect wood", "In-game T03 + planner unit tests.", combine(game("T03"), unit("wooden pickaxe"))),
    (7, "The AI can craft basic tools", "In-game T03 (wooden pickaxe) and T04 (stone pickaxe) + planner unit tests.", combine(game("T03", "T04"), unit("iron pickaxe", "plannable from scratch"))),
    (8, "The AI can locate food", "In-game T07 (hunting / harvesting).", combine(game("T07"))),
    (9, "The AI can establish basic shelter", "In-game T09 (starter base blueprint built block by block; the build only passes when every block is verified in the world) + ArchitectureDNA unit tests.", combine(game("T09"))),
    (10, "The AI can inspect vanilla item registries", "In-game T01 (live registry) + ItemDNA unit tests.", combine(game("T01"), unit("Acceptance 10"))),
    (11, "The AI can recognize compatible modded items", "ItemDNA unit test with an unfamiliar modded item + ModDNA adapter tests. No third-party 26.4 content mod was installed in the in-game run.", combine(unit("Acceptance 11", "Common-tag adapter"))),
    (12, "All six Avengers presets are selectable", "In-game T02 + HeroDNA unit tests.", combine(game("T02"), unit("Acceptance 12/13"))),
    (13, "Hero presets produce different equipment acquisition plans", "In-game T08 + PowerDNA unit tests.", combine(game("T08"), unit("Acceptance 12/13", "shield; Hawkeye"))),
    (14, "Natural language prompts create executable tasks", "In-game T03/T04/T08 prompts + 17 prompt unit tests.", combine(game("T03", "T08"), unit("Acceptance 14"))),
    (15, "AI memory survives application restarts", "MemoryDNA restart unit test + in-game T11 (memory written to disk). A full iOS app relaunch was not performed.", combine(unit("Acceptance 15"), game("T11"))),
    (16, "Manual takeover immediately stops AI control", "In-game T06: AI paused within 4 ticks of a real key press. On iPhone the touch controls emit the same key events but this was not verified on a device.", combine(game("T06")) + " (desktop Linux only)"),
    (17, "Performance settings function correctly", "In-game T10 + governor unit tests.", combine(game("T10"), unit("Acceptance 17"))),
    (18, "The GitHub Actions workflow generates downloadable artifacts", "This report is itself an artifact of the workflow run" + (f" ({run_url})" if run_url else "") + "; the release job attaches the IPA only if the iOS job succeeded.", "SEE CI"),
]

L = []
L.append("# TEST REPORT - Minecraft: Marvel AI V0.1.0 (Avengers Assemble)\n")
L.append(f"Generated {datetime.datetime.now(datetime.timezone.utc).strftime('%Y-%m-%d %H:%M UTC')}" + (f" by CI run {run_url}" if run_url else " locally") + ".\n")
L.append("Only results that were actually executed are reported. Device-specific tests are **not** marked as passed.\n")
L.append("## Acceptance tests (section 18)\n")
L.append("| # | Requirement | Result | Evidence |")
L.append("|---|---|---|---|")
for n, req, ev, res in matrix:
    L.append(f"| {n} | {req} | **{res}** | {ev} |")

L.append("\n## In-game acceptance run (real Minecraft 26.4 client)\n")
if ingame:
    L.append(f"Recorded run: Minecraft {ingame.get('minecraft')}, Fabric, seed {ingame.get('seed')}, renderer: {ingame.get('renderer')}, "
             f"date: {ingame.get('date', 'see git history')}. The AI played a fresh survival world through ordinary key/mouse input.\n")
    L.append("| ID | Test | Result | Time (s) | Notes |")
    L.append("|---|---|---|---|---|")
    for r in ingame["results"]:
        notes = "; ".join(f"{k}: {str(v)[:160]}" for k, v in r.items() if k in ("prompt", "finalStatus", "moved", "aiDriving", "pausedWithin4Ticks", "resumedAfterIdle", "afterStop", "planningInterval", "progress", "inventory", "error"))
        L.append(f"| {r['id']} | {r['name']} | **{r['result']}** | {r.get('seconds', 0):.0f} | {' '.join(notes.replace('|', '/').split())} |")
else:
    L.append("No in-game run results were found.\n")

passed = sum(c["status"] == "PASS" for c in cases)
failed = sum(c["status"] == "FAIL" for c in cases)
L.append(f"\n## Engine unit tests (this run): {passed} passed, {failed} failed, {len(cases) - passed - failed} skipped\n")
L.append("| Class | Test | Result | Time (s) |")
L.append("|---|---|---|---|")
for c in cases:
    L.append(f"| {c['class']} | {c['name']} | {c['status']}{(' - ' + c['msg']) if c['msg'] else ''} | {c['time']:.2f} |")

L.append("\n## Not verified in V0.1.0\n")
L.append("- Installation and play on an iPhone 16 Pro / iPad (no device was available to the build agent).")
L.append("- JIT enablement, touch-control takeover and battery/thermal adaptation on iOS.")
L.append("- Third-party Fabric content mods for 26.4 in a live game (modded-item support is covered by unit tests only).")

os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
with open(out, "w", encoding="utf-8") as fh:
    fh.write("\n".join(L) + "\n")
print(f"wrote {out}: {passed} unit passed, {failed} failed, in-game results: {len(ig)}")

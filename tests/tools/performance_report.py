#!/usr/bin/env python3
"""Writes docs/PERFORMANCE-REPORT.md from the recorded V0.1.1 in-game results (V10 particle budget, V12, V13)."""
import json, os, sys
root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
d = json.load(open(sys.argv[1] if len(sys.argv) > 1 else os.path.join(root, "tests/in-game/results-v011.json")))
r = {x["id"]: x for x in d["results"]}
g = lambda s, k: str(r.get(s, {}).get(k, "not recorded"))
L = ["# Performance Report — V0.1.1", "",
     "## What was measured, and where", "",
     f"All numbers below come from the recorded in-game run: {d.get('renderer')}, Minecraft {d.get('minecraft')}, seed {d.get('seed')}.",
     "**They are desktop numbers with a software renderer. They are not iPhone measurements.** Frame rate, memory use, heat and battery on an iPhone or iPad were **not measured**, because no device was available for this build. The frame rate below is from software rendering and says nothing about a phone.", "",
     "## Five AI players running (V13)", "",
     "Sampled every 10 seconds while the five Avengers AI players gathered, crafted, ate, built and fought:", "",
     "> " + g("V13", "performance"), "",
     "The server tick budget is 50 ms (20 ticks per second). Each AI player re-evaluates its goal every 20 ticks; pathfinding runs only when a goal needs a new path.", "",
     "## Performance presets change real workloads (V12)", "",
     "> " + g("V12", "measured"), "",
     "| Preset | Power effect scale | LivingPlayer AI mode | Render distance | Particles |",
     "|---|---|---|---|---|",
     "| Battery Saver | 0.25 | Efficiency | 6 | Decreased |",
     "| Balanced | 0.6 | Balanced | 10 | All |",
     "| Cinematic | 1.0 | Advanced | 12 | All |",
     "| Hollywood Ultra | 1.5 | Advanced | 16 | All |", "",
     "The particle numbers are counted on the server for the same power (Energy Pulse) at each budget. The render distance and AI planning interval are read back from the game after the preset was applied.", "",
     "## Recommendations for iPhone (not measured)", "",
     "* Start with **Battery Saver** or **Balanced**, and enable JIT (INSTALLATION.md). Without JIT, Java runs far too slowly for an AI SMP.",
     "* Five AI players add server work on top of the normal game. If the game stutters, dismiss the SMP or use fewer characters (Friends and Family with 1–2 characters).",
     "* iOS stops the game in the background, so nothing runs while the app is suspended.", ""]
open(os.path.join(root, "docs/PERFORMANCE-REPORT.md"), "w").write("\n".join(L))
print("ok")

#!/usr/bin/env python3
"""Writes docs/POWER-GUIDE.md from presets/powers/*.json and the STATUS table in PowerEngine.java."""
import json, os, re
root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
P = lambda *a: os.path.join(root, *a)
powers = json.load(open(P("presets/powers/powers.json")))["powers"]
effects = json.load(open(P("presets/powers/effects.json")))["effects"]
sac = json.load(open(P("presets/powers/sacrifice.json")))
java = open(P("minecraft-ai-mod/src/main/java/com/zmf/ai/marvel/power/PowerEngine.java")).read()
status = {}
m = re.search(r'for \(String id : List\.of\((.*?)\)\)\s*STATUS\.put\(id, "implemented"\)', java, re.S)
for i in re.findall(r'"(\w+)"', m.group(1)): status[i] = "implemented"
for i, s in re.findall(r'STATUS\.put\("(\w+)", "(\w+)"\)', java): status[i] = s
L = ["# Power Guide — V0.1.1", "",
     "All powers are server-side game mechanics (damage, attributes, abilities, effects, movement), with particle and sound effects.",
     "They need no vanilla items. Every power below was activated and measured on its own by the V10 in-game test (see TEST-REPORT.md).", "",
     "**Status:** *implemented* means it works as described. *partial* means it works within the stated limitation. *unavailable* means it is not offered.",
     "No power is listed as working unless it was tested.", "",
     "## Earning Power Cores", "",
     "* **Sacrifice Chamber**: items are removed from your inventory and Power Cores are credited once. The same request replayed is rejected.",
     "* **XP Reactor**: 100 experience points = 5 Power Cores. The XP is deducted exactly. Auto-convert and an XP reserve are optional.",
     "* **Progression modes**: 1×, 5×, 25×, 100× multiply the cores earned. **God Emperor Mode** asks for confirmation, then unlocks every implemented power and the God Emperor Doom preset. Its toggles (no cooldown, no energy cost, no damage, free flight, no limits) are server-side and only apply in worlds where you may change the rules.",
     "",
     "Sacrifice values (Power Cores per item): " + ", ".join(f"`{k}` {v:g}" for k, v in sac["values"].items()) + ". Other items are valued by rarity.", "",
     "## The 30 powers", "", "| # | Power | Inspired by | Type | Cost | Energy | Cooldown | AI may use | Status | Limitation |", "|---|---|---|---|---|---|---|---|---|---|"]
counts = {}
for p in powers:
    st = status.get(p["id"], "unavailable"); counts[st] = counts.get(st, 0) + 1
    L.append(f"| {p['num']} | **{p['name']}** (`{p['id']}`) | {p['inspiration']} | {p['kind']} | {p['cost']} | {p['energy']:g} | {p['cooldown']/20:g}s | {p['ai']} | {st} | {p['limitation'] or '—'} |")
L += ["", "Totals: " + ", ".join(f"{v} {k}" for k, v in sorted(counts.items())), "",
      "## Effects (13)", "", "Real Minecraft status effects bought with Power Cores, up to the listed amplifier.", "", "| # | Effect | Minecraft effect | Cost | Max level |", "|---|---|---|---|---|"]
for e in effects:
    L.append(f"| {e['num']} | {e['name']} | `{e['effect']}` | {e['cost']} | {e.get('maxAmplifier', 0) + 1} |")
L += ["", "## Using powers", "",
      "* **M**: Power Command Center. Unlock, toggle, select, use, set whether the AI may use a power, and build the Power Fusion loadout.",
      "* **R**: radial power wheel. **V**: use the selected power. The HUD shows Power Cores, energy, the selected power and its cooldown.",
      "* **Power Fusion** enables your saved loadout together. If two abilities conflict (the flight types), the stronger one is kept and the other is reported as skipped. Nothing is silently dropped.",
      "* The effect scale (particles) follows the performance preset: Battery Saver 0.25, Balanced 0.6, Cinematic 1.0, Hollywood Ultra 1.5.",
      "* On multiplayer servers, powers only work where the ZMF runtime is installed on the server. Rule changes (modes, God Emperor) are limited to the world owner or operators.", ""]
open(P("docs/POWER-GUIDE.md"), "w").write("\n".join(L))
print(counts)

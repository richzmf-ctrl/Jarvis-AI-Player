# Compatibility and limitations - V0.1.0

## Supported
| Component | Version |
|---|---|
| Minecraft: Java Edition | 26.4 (the AI mod targets this version only) |
| Fabric loader | 0.20.1 or newer |
| Fabric API | 0.169.4+26.4 or newer for 26.4 |
| Java in game | 25 (bundled iOS runtime from the upstream launcher) |
| iOS/iPadOS | 16+ (launcher); built with Xcode 16.4 on macOS 15 |
| Other Minecraft versions | The launcher still installs and plays any version it supported upstream, without the AI. |

## What the AI does in V0.1.0 (verified in a real 26.4 client, see TEST-REPORT.md)
Walk/sprint/jump/swim, A* navigation with digging, pillaring and bridging, mining with the right
tool, collecting drops, crafting in inventory and at a crafting table, furnace smelting and
cooking in real time, smithing upgrades, equipping armour/shield, eating, hunting and
harvesting crops (with replanting), fighting hostile mobs, escaping lava/fire/drowning,
sleeping or sheltering at night, building blueprints block by block, remembering bases and
chests, hero loadouts from PowerDNA, open-ended progression.

## Not automated yet (the AI tells you instead of pretending)
* Enchanting, brewing, villager trading, animal breeding, fishing.
* Nether/End travel (portals are not built or used automatically); returning to a base in
  another dimension.
* Items that only exist as structure loot (e.g. elytra, totems, trident): the planner reports
  the limitation. `find a village` etc. explores using observable block signatures only.
* Optional local language model: interface present, no model bundled (local-ai/README.md).
* Modded items: recognised and scored from the live registry, tags and components; modded
  machines with custom menus are not operated.

## Known gameplay limits
* The starter shelter is a small 5x5 hut (2-block walls, flat roof). A build is only reported
  as complete when every block has been checked in the world; otherwise the AI reports how
  many blocks are missing instead of claiming success.
* The AI can still die (e.g. ambushes at night, falls in caves). It does not press
  Respawn for you and does not go back for dropped items: respawn yourself, then give it a
  new goal.
* Pathfinding is local (searches a bounded area); very long trips go in stages and can fail
  in complex terrain, in which case the task is reported as failed.

## Platform limits
* iOS suspends background apps: the AI only runs while the game is in the foreground.
* JIT must be enabled for usable performance (see INSTALLATION.md).
* Multiplayer: automation is off by default per server; it uses only normal client input
  and never sends commands, bypasses anti-cheat or fakes permissions. On servers the AI does
  not use X-ray-like knowledge: it only targets ores it can see exposed to air.
* The game clock is never accelerated; smelting and growth take their normal time.

## Not tested on a device
The IPA was built in CI only. Installation, JIT, touch takeover and performance on an
iPhone/iPad have not been verified by the developer of this build; see TEST-REPORT.md.

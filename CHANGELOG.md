# Changelog

## V0.1.0 - Avengers Assemble (first release)

Developer: ZMF Technologies. Based on Zenith Launcher v1.0.3 (GPL-3.0).

### Launcher (iOS / iPadOS)
* Fork of Zenith Launcher v1.0.3 with every upstream feature kept: Microsoft sign-in,
  version installation, Fabric/mod installs, multiplayer, skins, resource packs, touch
  controls, Java runtimes, graphics settings, JIT support, saves.
* Rebranded to "Minecraft: Marvel AI" (bundle id `com.zmftechnologies.marvelai`).
* New **Marvel AI** dashboard with 10 tabs: Play, AI Command Center, Hero Presets, Active
  Missions, Equipment Analysis, PowerDNA, Mod Manager, AI Memory, Performance Settings,
  App Settings. Live status line and activity feed from the running game.
* "Marvel AI" entry in the in-game menu.
* The ZMF LivingPlayer AI mod is bundled and copied into Fabric instances at launch.

### ZMF LivingPlayer AI (Fabric mod for Minecraft Java 26.4)
* LivingPlayer AI controls your own player through ordinary key and mouse input: walking,
  jumping, sprinting, swimming, mining, placing, attacking, using items, opening menus.
* Behaviour tree tasks + utility AI reflexes (escape lava/fire, flee, eat, fight, shelter)
  + HTN-style item planner + A* pathfinding with digging, pillaring and bridging.
* Modes: Manual, AI Assistant, Shared Control, Autonomous, Cinematic Observer.
* Instant takeover: any movement key or camera movement pauses the AI on the same tick.
  Emergency stop key (J) releases all keys and returns to Manual.
* Missions: gather, craft (inventory and crafting table), smelt/cook in furnaces, smithing,
  equip armour and shields, eat, hunt and harvest food, build blueprints, follow, return
  to base, survive the night, open-ended progression (7 stages).
* ItemDNA reads the live item registry and recipes (vanilla and mods) and scores items.
* PowerDNA weights (35/25/15/10/10/5 by default) editable in the dashboard or config.
* HeroDNA: six Avengers presets (Black Widow, Iron Man, Captain America, Thor, Hulk,
  Hawkeye) as JSON, importable custom presets.
* ArchitectureDNA: 8 blueprints incl. 6 hero headquarters, built block by block with
  materials the AI gathers itself.
* MemoryDNA: per-world memory (bases, chests, structures, deaths, missions) saved to disk.
* ModDNA: mod fingerprinting and common-tag adapters for modded items.
* SurvivalDNA: food, health and night handling.
* PromptDNA: natural language (`@ai ...` in chat, `/zmf ...`, K key or the dashboard).
* Performance modes Efficiency, Balanced, Advanced, Adaptive.

### Known limitations
See docs/COMPATIBILITY.md.

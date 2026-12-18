# Changelog

## V0.1.2 - Multiverse

Developer: ZMF Technologies. Target: Minecraft Java 26.4.1, Fabric loader 0.20.1, Fabric API 0.169.5+26.4.1.

### ZMF Multiverse (new addon mod, `ZMF-Multiverse-V0.1.2.jar`)
* **Universes before any decision**, each with its own original cast: Earth-Prime, Earth-Gifted (a school of gifted mutants-style people: Ilse Varga, Kai Tempest, Frostline, Ferrum, Wisp) and Earth-Frontier (an explorer family: the Aldous family, Granite, Overlord Kesh). The natives spawn the first time you visit, as AI players with their own powers and relationships.
* **Earth-Prime**: the real Earth at 1:1 (1 block = 1 m) from open Terrarium elevation tiles (no key), with real oceans and coasts. Buildings, roads and lakes come from OpenStreetMap through Overpass. `/multiverse earth <lat> <lon>` or a named place (New York, London, Paris, Tokyo, Sydney, Rio, Grand Canyon, Everest, Cairo, San Francisco). Height range -512 to 2031.
* **Sol Cosmos**: the Moon and Mars at real radius (world border = circumference) and real gravity (0.165 g and 0.379 g), plus custom planets Asterion (0.08 g) and Kragg (1.35 g, lava seas). Flying to a planet needs creative/spectator or the Cosmic Flight power.
* **Decision timelines**: `/multiverse split <decision>` copies the world into a new branch save (the original is never touched), and `/multiverse what_if <character>` flips a character's hero/villain choice in the branch. When an AI player ascends, a clickable "what if" offer appears. `/multiverse tree` shows the lineage.
* **Universe clones ("download universe" engine)**: `/zmfclone start <name> i-have-permission` records the chunks your client receives on a server you own or may copy; `/multiverse clone import <name>` turns the capture into a dimension. No packets are sent and nothing is bypassed.
* Multiverse screen (**U**). Worlds using these dimensions open without the "experimental settings" warning.

### AI players
* Iron and diamond progression: mining at the right depths with lava and water safety, real furnace smelting, iron and diamond tools, iron armour that is worn.
* **Become superheroes or super villains**: path from alignment or traits, path powers unlocked with earned Power Cores, duels where the loser yields. New "Heroes vs Villains SMP" preset.
* Recovery: relocating when boxed in, digging out of fallen gravel, wider furnace placement, no night-time walk home while underground.

### Launcher
* Installs both the Marvel Runtime and the Multiverse jar. Dashboard "MULTIVERSE · V0.1.2", JIT guide row.
* Documented why JIT cannot be built into the IPA or done from a cloud PC, and the one-time pairing setup (INSTALLATION.md). The pairing file is never bundled.

### Tests
* Multiverse in-game suite M01–M13 and progression suite P01–P06 (`runAutotest012`), plus Earth data unit tests. Results are in TEST-REPORT.md. No test was run on an iPhone.

### Known limitations
* True 1:1 distances between planets and stars are not possible in Minecraft: planets are separate dimensions.
* Live OpenStreetMap download was not tested in CI (the test network blocks Overpass); buildings were verified with a recorded fixture.
* Clones contain only chunks the client received.

## V0.1.1 - Avengers Evolved

Developer: ZMF Technologies. Target: Minecraft Java 26.4.1, Fabric loader 0.20.1, Fabric API 0.169.5+26.4.1.

### Launcher (iOS / iPadOS)
* **Automatic JIT request**: on Play, the launcher asks TrollStore, StikDebug (iOS 17.4+ / iOS 26) or SideStore to enable JIT for the game process. The game starts by itself once JIT is on, and there is an "Ask again" button. iOS does not allow an app to enable JIT for itself, so one of these helpers is still required.
* **Fix for "Failed to download 26.4.1.jar: A TLS error…"**: secure downloads are retried with back-off, then fall back to the BMCLAPI mirror. Mirrored files are kept only if they match Mojang's official SHA-1. New setting: General → "Mirror fallback (verified)".
* **One-tap setup**: Minecraft 26.4.1 Fabric profile, its own "Marvel AI" game folder, Fabric API from Modrinth, and the ZMF Marvel Runtime.
* **On-device speech**: AI players' chat lines are spoken with AVSpeechSynthesizer, using each character's voice pitch and rate.
* Dashboard: "AVENGERS EVOLVED · V0.1.1", JIT status row, setup status.

### ZMF Marvel Runtime (Fabric mod, client + server)
* **AI SMP**: five AI player entities with their own inventory, hunger, health, XP, memory and relationships. A utility AI picks goals: gather, mine, craft tools, find food (crops, berries, hunting), build a 5×5 shelter, fight or flee, follow, stay, explore and socialize. Failed tasks are reported and recovered from. Seven SMP presets. Chat orders map to validated intents. AI players respawn after death. Dismissed SMPs are archived, never deleted.
* **Character Creator** (HumanDNA + 12 PersonalityDNA traits), **Character Collection**, **RelationshipDNA**. Characters inspired by real people are labelled "(AI simulation)". There is no voice cloning.
* **Power Cores**: Sacrifice Chamber (items removed, replay-safe), XP Reactor (100 XP = 5 cores, auto-convert, reserve), progression modes 1×/5×/25×/100×, and **God Emperor Mode** (with confirmation, admin-only on servers, god toggles).
* **30 powers** (25 implemented, 5 partial; see POWER-GUIDE.md) and **13 effects**. Energy, cooldowns, levels, AI-use permission per power, Power Fusion with conflict handling, and a radial power wheel (R) and cast key (V).
* **11 hero presets**, including Hawkeye, Falcon, War Machine, Winter Soldier, Nick Fury and God Emperor Doom. Character switching keeps cores, unlocks and per-hero loadouts.
* **RealitySKIN** armor detection. **Cinematic Observer**. **Universe History** with real events only. **PerformanceDNA** presets that change real workloads.
* 16-item Marvel menu (M), with HUD for cores, energy, selected power and cooldown.
* **LivingPlayer AI V4 — Autonomous Ascension**: `@ai ascend` earns and spends Power Cores through legitimate gameplay. When the AI dies while driving, it presses Respawn (never in hardcore) and retries.
* Multiplayer separation: per-player profiles. Only the owner or operators can change rules.

### Tests
* New in-game suite `runAutotest011` (V01–V17) covers 34 of the 35 acceptance tests on a desktop JVM. The V0.1.0 suite was re-run on 26.4.1. Engine unit tests now cover 11 presets. Results are in TEST-REPORT.md. No test was run on an iPhone.

### Known limitations
* Custom PNG skins and hero suit textures/models are not included. AI players use vanilla default skins.
* AI players craft wooden and stone tools only. They do no smelting, armour, enchanting or Nether travel.
* Multiplayer with a second client was not tested.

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

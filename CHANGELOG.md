# Changelog

## V0.1.1 — Avengers Evolved: Definitive Edition (2026-12-18)
First Windows release. Includes everything from the V0.1.0 and V0.1.1 specifications that is implemented so far.

### Windows launcher
- 22 sections:
  - Home, Continue Universe, Create AI SMP, My Universes, Minecraft Versions, Multiplayer;
  - AI Players, Character Creator, Hero Presets, Power Command Center, Sacrifice Chamber, XP Reactor, RealitySKIN, Character Collection, AI Controller, Cinematic Observer, Universe History;
  - Mod Manager, Shader Manager, Performance Center, Settings, Updates.
- Featured **Become God Emperor Doom** action, with confirmation.
- Installs the Fabric 26.4 profile and a dedicated "Minecraft: Marvel AI" profile into the official Minecraft Launcher, which handles Microsoft sign-in. No Minecraft files are redistributed.
- Version adapter: checks Mojang's version list, required Java, and Fabric Loader and Fabric API availability. Unsupported versions are clearly marked.
- Performance presets (Potato → Hollywood Ultra) change Java memory, video options and the AI and effects workload.
- Storage report, zipped world backups with retention, log cleanup, crash and log viewer, update check, optional llama.cpp connection test.
- Per-user Setup.exe (no admin) and portable zip, with a bundled jlink Java 25 runtime and SHA-256 checksums.

### ZMF Marvel Runtime (Fabric mod for Minecraft 26.4)
- Autonomous AI players:
  - real inventory, hunger and XP;
  - gather, mine, craft at a placed table, smelt, hunt, eat, fight, build blueprints, socialise, explore;
  - utility brain, strategy memory, task watchdog, relationships, memories;
  - persistence and respawn.
- 7 SMP templates. Character library and skins from the launcher.
- Sacrifice Chamber and XP Reactor with exact fixed-point Power Core accounting.
- 30 powers, 13 EffectDNA effects, Power Fusion, 5 ascension modes, God Emperor mode with configurable rules.
- 11 hero presets with RealitySKIN suit detection and particle effects.
- Radial power wheel, Command Center, HUD, AI Controller with 6 modes and natural-language orders, emergency manual takeover.
- Cinematic observer, Universe History, Character Collection, export.
- UniverseDNA saves: checksum, atomic writes, rotating backups, corruption quarantine, V0.1.0 migration.
- Launcher hand-off: create or continue a world straight from the launcher, plus queued launcher actions.

### Known limitations
Custom 3D armor meshes, voice, offline simulation, lifesteal heart rules and the launcher's own Microsoft sign-in are not implemented. Nothing was benchmarked on a GT 1030. See docs/TEST-REPORT.md.

# V0.1.0 feature status

States: **Implemented and tested** · **Implemented but not device-tested** · **Experimental** · **Blocked by platform restrictions** · **Not yet implemented**

"Tested" in V0.1.0 means covered by automated tests in CI (unit tests, plus an iOS-Simulator integration test that joins a real vanilla 1.21.4 server, moves autonomously, chats, records and renders an episode). Nothing has been tested on a physical iPhone 16 Pro yet, so the CI-covered items are listed as *Implemented but not device-tested* until you run them on the phone. See the release's `TEST-RESULTS.md` for the CI run that built your IPA.

| Area | Feature | State |
|---|---|---|
| App | SwiftUI app, 17 sections, dark JARVIS theme | Implemented but not device-tested |
| Storage | SQLite: profiles, servers, memories, relationships, episodes, mods, settings; Keychain helper | Implemented but not device-tested (unit-tested) |
| Players | Creator (20 max), Randomizer, 20 personality presets, traits, voice, schedule | Implemented but not device-tested (unit-tested) |
| JPE V1 | Java protocol 769 (1.21.4): handshake, offline login, zlib compression, configuration, keep-alive, ping, chunk batches, re-configuration | Implemented but not device-tested (CI live-server test) |
| JPE V1 | Server List Ping (all Java versions) | Implemented but not device-tested (CI live-server test) |
| JPE V1 | Chunk decoding (paletted containers), block updates, entity tracking, tab-list names | Implemented but not device-tested |
| JPE V1 | Movement, A* pathfinding (walk, diagonal, step-up, drop ≤3, basic swimming) | Experimental |
| JPE V1 | Hand mining, combat vs hostile mobs, fleeing, death/respawn, dimension change handling | Experimental |
| JPE V1 | Server chat in/out, natural chat commands | Implemented but not device-tested |
| JPE V1 | Crafting, building, farming, trading, inventory sync, equipment, eating | Not yet implemented |
| JPE V1 | Microsoft account authentication (online-mode) | Not yet implemented |
| JPE V1 | Bedrock protocol – status ping (RakNet) | Implemented but not device-tested |
| JPE V1 | Bedrock gameplay protocol | Not yet implemented |
| Modes | Offline network player / Server-side synthetic (Bridge) / Local sandbox | Implemented / Experimental (bridge plugin, no fake-player spawning yet) / Not yet implemented |
| Brain | Craft Brain V1: reflex FSM + activity executor + utility planner per personality | Implemented but not device-tested |
| Brain | Personality drift, memories, friendships/rivalries, promises, base locations | Implemented but not device-tested |
| Local AI | Model manager (GGUF download/import/validation), fair scheduler | Implemented but not device-tested |
| Local AI | On-device LLM inference (llama.cpp / MLX) | Not yet implemented – dialogue is rule-based, grounded in real events |
| Scheduler | Multiple agents, staggered joins, device-limit enforcement, autonomous join/leave schedules | Implemented but not device-tested |
| Scheduler | iOS background: clean disconnect, finalise recordings, reconnect on return | Implemented but not device-tested |
| Scheduler | 24/7 background play | Blocked by platform restrictions |
| Performance | Memory/CPU/thermal/battery/storage monitor, profiles, auto-throttle | Implemented but not device-tested |
| Performance | Stress test runner 1/2/5/10/15/20 | Implemented but not device-tested – **20-player support is NOT verified** |
| Servers | Config packages: Java/Paper/Fabric/NeoForge, Bedrock, Geyser+Floodgate; whitelist, ops, gamerules; zip export; backups | Implemented but not device-tested |
| Servers | Phone-hosted Java/Bedrock dedicated server | Blocked by platform restrictions (official binaries can't run on iOS); native JARVIS server engine not yet implemented |
| Skins | Skin Forge: procedural 64×64 classic/slim, 8 outfits, pixel painter, 3D SceneKit preview, PNG import (incl. legacy 64×32)/export, duplication | Implemented but not device-tested |
| Skins | Showing custom skins to other players | Requires server plugin (SkinsRestorer); not done by JARVIS |
| Mods | Modrinth search/versions/install, SHA-512 verification, required-dependency resolution, loader/edition warnings, local import, enable/disable/remove | Implemented but not device-tested |
| Mods | CurseForge API | Not yet implemented (manual download → import workflow documented) |
| Mod Forge | Prompt → spec, 1.21.4 data pack (recipes w/ components, advancements, loot, functions), Bedrock behavior pack, pack icon, on-device validation tests, approval + backup before install | Implemented but not device-tested (unit-tested) |
| Mod Forge | Fabric Java mod | Source package only – **uncompiled** |
| Bridge | JARVIS AI Player Bridge (Paper): AI registry, [AI] tab disclosure, command restrictions, freeze/kick, event log | Experimental (compiled by CI when Paper repo reachable) |
| Voice | Distinct on-device TTS voice per AI player, volumes, mute, consent, on-device push-to-talk commands | Implemented but not device-tested |
| Voice | Simple Voice Chat proximity audio / Opus / Bedrock voice bridge | Not yet implemented |
| Recording | Lightweight replay recording per AI player (crash-safe JSONL) | Implemented but not device-tested (CI live-server test) |
| Recording | Live 3D POV video recording | Not yet implemented (no 3D renderer) |
| Studio | Highlight detection, boring-footage removal, time-lapse bridging, story ordering, H.264 render (720p/1080p, Shorts vertical), titles from real facts, thumbnail, description, chapters, SRT captions, multi-POV collab | Implemented but not device-tested (CI renders a real episode) |
| Studio | Video is a top-down map reconstruction with HUD/subtitles, no audio track | Known limitation |
| Export | Save to Photos, share sheet (Files/YouTube app), upload text sheet, approval status, content calendar | Implemented but not device-tested |
| Export | Direct YouTube API upload (OAuth) | Not yet implemented |
| Client | Playable integrated 3D Minecraft-compatible client | Not yet implemented |
| Client | Injecting into the official Minecraft app | Blocked by platform restrictions (and not attempted) |

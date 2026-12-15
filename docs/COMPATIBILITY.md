# Server compatibility matrix — V0.2.0

ZMF decides compatibility from the **protocol number** that the server reports in its status ping. A
version label such as "Paper 26.4" is not accepted as proof. The *Save & test* button in Servers
shows exactly what was detected.

## Minecraft Java versions (in the iOS app)

| Server version | Protocol | Status in the app | Evidence |
|---|---|---|---|
| **26.4** | 778 | **Primary target** | Upstream fork suites pass under Node 18 `--jitless`: 23/23 reference + native, 238/238 packet round-trips, 18/18 mineflayer gameplay. The engine's own 26.4 loopback multiplayer integration test also passes (five clients, spawn, chunks, movement, chat, kicks). Live public-server play: **untested**. |
| 26.3 | 777 | Not supported | minecraft-data has no protocol definition for it. The app refuses to connect. |
| 26.2 | 776 | Not supported | Same as 26.3. |
| 26.1.x | 775 | Upstream support, not ZMF-verified | Kept in the app bundle; covered by upstream PrismarineJS tests only. |
| 1.21.11 | 774 | Upstream support, not ZMF-verified | Kept in the app bundle. |
| Older (1.7–1.21.10) | — | Not in the iOS bundle | The desktop engine supports them through upstream PrismarineJS. The app trims them to save space; set `ZMF_KEEP_VERSIONS` when bundling to include more. |
| Bedrock Edition | — | Not supported for AI players | Bedrock humans can join a Java server through Geyser (see [HUMAN_PLAYERS.md](HUMAN_PLAYERS.md)). |

The 26.4 support comes from open, unmerged upstream pull requests: mineflayer #4261/#4263,
node-minecraft-protocol #1560/#1561 and minecraft-data #1358/#1359. They are pinned by commit in
`engine/compat/pins.json`. The pinned mineflayer branch's own `internalTest` gives 53 passed / 11 failed on
26.4. The failures are in physics, teleport and arm-swing tests that still expect older behaviour, and
they occur in the same way without ZMF's patches. Until upstream fixes or merges this, treat 26.4 as
**working but pre-release**.

## Server software

| Software | Status |
|---|---|
| Vanilla | Expected to work (protocol-level). Not tested live. |
| Paper / Purpur / Spigot | Expected to work. Plugins with custom GUIs and chest menus are unverified. |
| Fabric / NeoForge / Forge with client-required mods | Not supported for AI players. |
| Datapacks (One Block Earth) | **Tested on the official 26.4 server** (vanilla). Expected on Paper and Fabric servers that load datapacks; not tested there. |
| Server-side-only mods/datapacks | Unverified. |
| Lifesteal plugins/datapacks | Hearts are tracked if the plugin changes the player's real max-health attribute (`generic.max_health` / `max_health`). Kills and eliminations come from death and ban messages. Only server data is used. |
| Anti-cheat plugins | ZMF does not evade them. If one kicks or bans an AI player, the player stays disconnected. |

## Hosting

| Host | Notes |
|---|---|
| Self-hosted / LAN | Requires `online-mode=true`. Local-network permission is requested on first use. |
| Aternos | Start the server yourself from the Aternos panel. ZMF never starts it, never keeps it awake and never generates activity to stop it shutting down. Check Aternos's rules on automated players before connecting. |
| exaroton | Start the server from the exaroton panel. The exaroton API is not used. |
| Dedicated / other | Confirm that the host allows several logins from one IP address. Some hosts limit this. |

Every server must have the owner-approval and host-approval switches turned on before any AI player
connects.

## V0.2.0 upstream audit (December 2026)

| Component | 26.4 status | Used by ZMF |
|---|---|---|
| Official Minecraft server 26.4 | Released; Java 25; data pack format 129, resource pack format 104 | Test server and data generator (downloaded from Mojang, SHA-1 checked, never redistributed) |
| mineflayer / node-minecraft-protocol / minecraft-data | 26.4 in open pull requests (pinned above) | Yes |
| minecraft-data recipes | Some tag recipes miss item combinations (for example campfire from oak logs and charcoal) | The engine adds them from the official recipe groups (`engine/src/harvest/recipeVariants.js`) |
| prismarine-viewer | No 26.4 support found | No: ZMF renders its own POV |
| prismarine-auth | Device-code flow works with an approved Azure app | Yes (unchanged from V0.1.0) |
| MindCraft | MIT; skills reused, code generation disabled | Yes |
| llama.cpp | Pinned commit (see `ios/scripts/prepare-deps.sh`) | Yes |
| Fabric Loader | 0.20.1 is listed as stable for 26.4 by meta.fabricmc.net | No: not needed, no ZMF mod exists |

Licences are kept in the engine bundle's `THIRD_PARTY_NOTICES.md`.

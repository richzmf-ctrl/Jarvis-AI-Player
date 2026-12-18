# Compatibility and limitations — V0.1.2

## Supported
| Component | Version |
|---|---|
| Minecraft: Java Edition | **26.4.1** (the runtime targets this version only) |
| Fabric loader | 0.20.1 or newer |
| Fabric API | 0.169.5+26.4.1 or newer |
| Java in game | 25 (the iOS runtime bundled by the upstream launcher) |
| iOS/iPadOS | 16+ (launcher). Built with Xcode on macOS in GitHub Actions. |
| Other Minecraft versions | The launcher still installs and plays any version it supported upstream, without the Marvel runtime. |

The runtime jar contains both sides. In single-player everything runs in your game. On a server, powers and AI players need the jar on the server too. Without it, the client features that need the server show "Marvel runtime not active on this server" and stay disabled instead of pretending.

## Systems in V0.1.2 and how far they go

| System | State |
|---|---|
| AI SMP (5 AI players, 8 presets incl. "versus") | Working: see AI-SMP-GUIDE.md. Tested in-game (V02, V13, V16, V17, P01–P06). |
| AI progression | AI players mine iron, coal and diamond ore at the right depths (staircase and branch tunnels, lava and water checks), smelt in a real furnace, craft iron and diamond tools and iron armour and wear it. How far a run gets depends on the world; see TEST-REPORT.md for the measured milestones. |
| Hero or villain path | AI players choose a path from their traits, unlock path powers with Power Cores they earned, and fight duels (the loser yields at 6 HP or less). |
| ZMF Multiverse addon | Separate jar (`ZMF-Multiverse-V0.1.2.jar`). Universes with their own casts, Earth-Prime, Sol Cosmos planets, decision timelines, server clones. See MULTIVERSE-GUIDE.md. Tested in-game (M01–M13). |
| Character Creator / Collection / Relationships | Working: saved per world and in `zmf-ai/`. |
| Power Cores: Sacrifice Chamber, XP Reactor, modes 1×/5×/25×/100×, God Emperor | Working: server-side, saved with the world. |
| 30 powers | 25 implemented, 5 partial (Gamma, Water, Water Walking, Telekinesis, Reality Pulse). See POWER-GUIDE.md. |
| 13 effects | Working: real Minecraft status effects. |
| 11 hero presets + character switching | Working: switching keeps cores, unlocks and per-hero loadouts. |
| RealitySKIN | Detects the armor you really wear and shows the matching suit name and coverage. It does **not** change your model's appearance: there are no custom suit textures yet. |
| HollywoodDNA / cinematics | Particle and sound effects for every power and sacrifice, title cards and the Observer camera. Scaled by the performance preset. There are no custom 3D models or animations. |
| ModuleDNA power wheel (R) | Working. |
| Cinematic Observer | Working: the camera follows an AI player. |
| Universe History | Working: records real events only. |
| PerformanceDNA presets | Working: they change particles, AI planning interval, render distance and the effect budget. See PERFORMANCE-REPORT.md. |
| LivingPlayer AI V4 + Autonomous Ascension | `@ai ascend`: converts spare XP, sacrifices surplus non-tool items, gathers basics and unlocks the cheapest locked power. Other LivingPlayer abilities are as in V0.1.0. |
| Speech | On iPhone, AI chat lines are spoken with on-device AVSpeechSynthesizer voices. There is no voice cloning. |

## Not in V0.1.2 (documented, not faked)
* Custom player skins from PNG files, and hero suit textures/models. The AI players use the vanilla default skins.
* Hulk-sized custom model (Gamma uses Minecraft's real scale attribute instead).
* Moving water or terrain with powers, telekinesis on blocks, and weather or time changes by Reality Pulse.
* AI players: diamond armour, farming replant, enchanting, Nether/End travel.
* Multiverse: true 1:1 distances between planets and stars (planets are separate dimensions you fly to; their surfaces are 1:1 through the world border). Earth-Prime height is clipped to -512…2031. Live OpenStreetMap buildings were tested only with a fixture, not a live Overpass download. Server clones only contain chunks your client received.
* A local language model. Chat uses fixed, validated intents, and nothing generated is ever executed.
* Multiplayer was not tested with a second client in this build.
* LivingPlayer AI driving *your* player on 26.4.1: in the recorded regression run, finding food at night (T07: killed by mobs, respawned, no food found in 6 minutes) and the starter base (T09: 81 of 84 blocks, then timed out) failed. The other 9 V0.1.0 tests passed. See TEST-REPORT.md.

## Platform limits
* JIT: iOS does not let an app enable JIT for itself, so it cannot be built into the IPA. On iOS 26 the debugger must stay attached the whole session, so StikDebug (or TrollStore/SideStore) is still needed. The launcher requests it automatically when you tap Play. A cloud PC cannot create the pairing: it needs your iPhone on USB and a "Trust" tap (see INSTALLATION.md, "One-time pairing setup"). Without JIT the game is very slow.
* iOS suspends background apps. The game, the AI players and the speech stop when the app is not in the foreground. Nothing is simulated while it is suspended, and nothing is "caught up" later.
* The game clock is never accelerated, and no power changes time.
* No Minecraft files are bundled. Account sign-in and ownership checks are unchanged.
* On servers: no anti-cheat bypass and no fabricated permissions. Rule changes are limited to the world owner or operators. LivingPlayer automation of *your* player still needs `/zmf permit` per server.

## Not tested on a device
Every in-game test ran on a Linux desktop JVM with a software renderer. Installing, launching, JIT, touch controls, speech, frame rate, memory and battery on an iPhone or iPad were **not** verified. See TEST-REPORT.md.

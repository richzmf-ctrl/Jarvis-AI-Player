# Known limitations — V0.2.0 “One Block Earth”

Everything in the V0.1.0 list below still applies. V0.2.0 adds these:

## One Block Earth
- **Real-server tests use an offline-mode test server** on 127.0.0.1 with bots that have no Microsoft
  accounts, and some steps use labelled console fixtures (`give` for materials, `tp`, a glass work platform,
  `scoreboard players set` to skip hours of block breaking). The app itself only supports signed-in accounts.
- **No AI player has played a whole season.** The tests prove each mechanic on the official server, not
  that the five AI players can rebuild a region on their own. Hours-long autonomous runs are untested.
- **Engineering survival is not available.** Only strict survival is implemented (every block is placed
  by a player from its own inventory). The mode is shown as unavailable in the app.
- **Earth terrain is a coarse shell.** Each 1 m column is the surface block plus one block underneath.
  Buildings, roads, trees and landmarks are not in the blueprints; only their sites are listed.
- **Water is guessed from elevation** (at or below 0.5 m is treated as water). Rivers above sea level,
  lakes and coastlines are approximate. The globe in the app draws no coastlines.
- **True-position placement** puts most regions millions of blocks from spawn (beyond the world border for
  many). The default is an atlas near spawn, where distances between regions are not true.
- **InfiniteHarvest:** 125 of 1,686 items are unreachable in this preset and 176 are creative-only. The
  list is in the app (Encyclopedia → Unreachable).
- **Farms:** three designs are verified on the 26.4 server (cobblestone generator, tree farm, wheat farm).
  The other catalogue entries are described only and labelled “not built in V0.2.0”. Output rates are
  estimates until a farm is observed producing.
- **Wardrobe:** 338 garment definitions (179 designs) exist, below the 500 target. Garments are dyed
  leather armour with ZMF data; they have no custom 3D models.
- **Economy:** balances come only from inventories and containers that AI players have observed. Coins in
  unobserved chests or with other players are unknown, and conservation alerts can then be false alarms.
- **History content** is a game. Dates carry precision labels; biblical-narrative ages are labelled as
  scripture and tradition, not archaeology. Alternate history is off by default. Nothing is dated after
  December 2026.
- **Population above five** needs one separately signed-in Microsoft account per AI player and has never
  run on a phone. Beyond five, expect heat and slower decisions.
- **Fabric:** evaluated but not used. Fabric Loader 0.20.1 supports 26.4, but ZMF ships no mod: the datapack
  does everything server-side, so vanilla clients and datapack-only hosts work.
- **Hosts:** the server package is a datapack plus an optional resource pack. Hosts that block uploaded
  datapacks (or custom jars) cannot run it; ZMF does not work around host rules and never starts or
  keeps hosted servers awake.
- **Installers** were tested on Linux (bash) and with PowerShell 7 on Linux. The Windows job in
  `integration-tests.yml` runs them on a real Windows runner only when the repository owner accepts the
  Minecraft EULA for CI.

## App
- The Earth tab, globe and region views are compiled and the simulator tests pass, but they have not
  been used on a physical iPhone.
- POV frame-rate profiles are targets. The FPS button in Live POV shows what the device actually reaches.
- In-app clothing is not drawn in Live POV (entities are still boxes).

# Known limitations — V0.1.0

## Platform
- **Background execution.** iOS suspends apps shortly after they leave the screen. AI players then log
  out cleanly (the default) or time out. ZMF does not use background audio, location, VoIP or other
  unrelated permissions to stay alive. Chronos schedules run only while the app is open.
- **No device testing yet.** Only simulator tests and an arm64 compile have run. See [PERFORMANCE.md](PERFORMANCE.md).
- **Unsigned IPA.** You must sign it yourself ([INSTALL.md](INSTALL.md)).
- **JIT-less JavaScript.** nodejs-mobile runs V8 without JIT on iOS (an App Store rule). Pathfinding and
  packet parsing are slower than on a desktop. WebAssembly is unavailable; the only wasm dependency is
  Bedrock-only and is not used.
- **Memory.** No increased-memory-limit entitlement is requested (it needs a paid developer profile). Large
  models may be terminated by iOS.

## Minecraft
- **26.4 is pre-release support.** It relies on unmerged upstream pull requests. The pinned mineflayer
  branch still fails 11 of its own 64 internal tests (physics, teleport and arm-swing expectations).
  Expect rough edges such as rubber-banding after teleports.
- **26.2 and 26.3 are unsupported.** minecraft-data has no protocol definition for them.
- **Not tested on a real server or with a real Microsoft account** in this environment.
- **Microsoft approval.** The recommended sign-in needs your own Azure application with Minecraft
  services access, which Microsoft must approve. The upstream client option may be limited by Microsoft.
- **Hearts are only as good as the server data.** If a Lifesteal plugin stores hearts without changing
  max health and without chat messages, ZMF shows "hearts unknown" rather than guessing.

## AI
- Small on-device models plan less well than large cloud models. Without a model, the rule-based planner
  only follows a survival progression, and players do not chat.
- Building is limited to registered plans (the *Starter hut* and plans saved through the engine). There is
  no free-form architecture.
- Gathering, crafting, food and shelter skills come from MindCraft but **have not been run end to end in
  this environment**. The loopback test server does not simulate block breaking or item drops.

## Rendering & recording
- The POV uses flat colours per block type (no textures, no block models, no lighting). Resource-pack
  rendering is not available in V0.1.0.
- Entities are boxes with name tags. Held items, armour and animations are not drawn.
- Recording captures the rendered POV only (no game audio, no microphone).
- The engine's replay JSONL (`replays/*.jsonl`) is written, but there is no in-app replay player yet.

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

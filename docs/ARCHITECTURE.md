# Architecture and component reuse

```
┌──────────────────────────── iOS app (Swift, arm64) ─────────────────────────────┐
│ SwiftUI screens ── AppModel ──┬── EngineBridge (NWListener 127.0.0.1, token, NDJSON)
│                               ├── KeychainStore  ◄── keychain.get/set/delete (zmf.auth.*)
│                               ├── LlamaEngine ── zmf_llm.c ── llama.xcframework (Metal)
│                               │        ▲ llm.complete {messages, grammar}
│                               ├── POVRenderer (SceneKit) ◄── pov.mesh / pov.frame
│                               ├── MapStore ◄── map.tiles / map.positions
│                               └── RecordingStudio (AVAssetWriter → MP4, clips, recaps)
│                                                                                    │
│  NodeRuntime: node_start() on its own thread (nodejs-mobile 18.20.4, --jitless)    │
│  └─ MindCraft Mobile engine (engine/)                                              │
│       Engine ─ ClientManager ─ VirtualClient × N ─ mineflayer (26.4 forks) ─ TCP ──┼──► Minecraft server
│              ─ AgentRuntime × N ─ reflexes · rule planner · InferenceScheduler     │
│              ─ PlayerDNA memory · LifestealTracker · Journal · Chronos · WorldMap  │
└────────────────────────────────────────────────────────────────────────────────────┘
```

- One shared on-device model serves every AI player. The `InferenceScheduler` gives priority to
  emergencies and human chat (0–1) over routine planning. It merges repeated requests from the same
  agent and holds routine work back when the device is under thermal pressure.
- Every action the model picks is JSON that the GBNF grammar constrains during sampling. It is then
  validated again against the live skill registry. The model cannot run code, chat commands or cheats.
- Deterministic reflexes (lava, drowning, nearby hostile mobs, hunger) run every 500 ms without the model.
- The administrator map and POV are **views for the user only**. Agents know only what PlayerDNA holds:
  places they saw or built, or were told about in chat.

## What was reused, adapted, or written for ZMF

| Component | Origin | How it is used |
|---|---|---|
| mineflayer, node-minecraft-protocol, minecraft-data, prismarine-chunk/item/physics/windows | PrismarineJS (MIT). 26.4 support from open PRs, pinned by commit | **Reused** unmodified, apart from MindCraft's patches and a one-line rebase |
| mineflayer-pathfinder, -pvp, -collectblock, -armor-manager, -auto-eat | npm (MIT) | **Reused**, with MindCraft's patches |
| prismarine-auth | PrismarineJS (MIT) | **Reused**; the token cache is backed by the iOS Keychain |
| MindCraft `skills.js`, `world.js`, `mobs.js`, `mcdata.js`, `tick.js` | mindcraft-bots/mindcraft @ a678dd2a (MIT) | **Reused unmodified** as the skill library |
| MindCraft bot initialisation, modes and the `newAction` concept | MindCraft | **Adapted**: init reproduced in `mindcraftBridge.js`; `newAction` and cheat mode disabled |
| Composite skills (gatherWood, craftWoodenTools, buildShelter, …) | ZMF | **Written**, built only from MindCraft primitives |
| Agent runtime, grammar, scheduler, PlayerDNA, Lifesteal, Chronos, map, POV feed, bridge | ZMF | **Written** |
| nodejs-mobile 18.20.4 | nodejs-mobile (MIT/Node) | **Reused** prebuilt framework (SHA-256 pinned) |
| llama.cpp / ggml | ggml-org (MIT) @ b13306 | **Reused**, built from source by the upstream xcframework script |
| prismarine-viewer | PrismarineJS | **Not used**: it needs WebGL and a browser. ZMF's SceneKit renderer is native. |

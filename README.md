# ZMF MindCraft — AI SMP Engine V0.1.0 “The Lifesteal Era”

Developer: **ZMF Technologies** · Founder: Zachary Froelicher · Development: Claude Code

A native iOS app (Swift/SwiftUI, arm64) that runs several autonomous AI Minecraft Java Edition players
on one iPhone. Each AI player is a real multiplayer client: it signs in with its own Microsoft account,
connects to a real server and plays through the normal game protocol. Decisions come from a language
model running **on the phone** (llama.cpp with Metal). No paid AI API and no external AI computer are
needed.

> Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.

## What is in this repository

| Path | What it is |
|---|---|
| `engine/` | **MindCraft Mobile**: the Node.js engine embedded in the app (nodejs-mobile, Node 18, `--jitless`). Mineflayer clients, the validated skill registry (MindCraft skills), agents, memory (PlayerDNA), Lifesteal tracking from server data, Chronos scheduling, world map, POV feed. |
| `engine/compat/pins.json` | Exact commits of the open upstream Minecraft 26.4 pull requests the engine runs on. |
| `ios/` | The SwiftUI app: loopback bridge to the engine, Keychain token storage, llama.cpp inference shim, SceneKit POV renderer, AVFoundation Recording Studio, 14 screens, XCTest suites. |
| `.github/workflows/build-ios.yml` | CI: engine tests, the upstream 26.4 protocol suites, inference shim test, simulator tests, arm64 device build and **`ZMFMindCraft-V0.1.0.ipa`**. |
| `docs/` | Installation, Microsoft sign-in setup, compatibility matrix, architecture and reuse, performance, known limitations, acceptance tests, V0.2.0 roadmap, human players. |

## Quick facts

- **Minecraft Java 26.4 (protocol 778)** is the primary target. It is checked by protocol number, never
  by the server's version label. Support comes from unmerged upstream PrismarineJS pull requests pinned
  by commit; see [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md).
- **Legitimate accounts only.** Microsoft device-code sign-in on Microsoft's own page; tokens live only in
  the iOS Keychain; ownership of Minecraft Java is verified; duplicates are rejected. No offline-mode or
  cracked play. See [docs/MICROSOFT_AUTH.md](docs/MICROSOFT_AUTH.md).
- **No generated code.** The model can only choose actions from a fixed, validated skill registry
  (grammar-constrained JSON). MindCraft's `newAction` and cheat mode are disabled.
- **Server rules come first.** Players connect only after you confirm that the server owner and the host
  allow it. Kicks, bans and allowlists are honoured. ZMF never starts hosted servers and never keeps
  them awake.
- **Honest status.** What has and has not been tested is in
  [docs/ACCEPTANCE_TESTS.md](docs/ACCEPTANCE_TESTS.md). No physical iPhone has run this build yet.

## Build

CI builds everything on `macos-15`. To build locally on a Mac with Xcode 16:

```bash
cd engine && bash scripts/vendor-compat.sh && npm ci && npm test && cd ..
bash ios/scripts/prepare-deps.sh          # nodejs-mobile, llama.cpp xcframework, engine bundle
cd ios && xcodegen generate && open ZMFMindCraft.xcodeproj
```

Installing on an iPhone: [docs/INSTALL.md](docs/INSTALL.md).

## Licences

ZMF code: all rights reserved by ZMF Technologies unless stated otherwise. Bundled third-party code
keeps its own licence: MindCraft (MIT), PrismarineJS packages (MIT), nodejs-mobile (MIT and Node.js
licences), llama.cpp/ggml (MIT). The engine bundle carries `THIRD_PARTY_NOTICES.md`. No Mojang game
assets are included. Downloadable models have their own licences, which you must accept in the app.

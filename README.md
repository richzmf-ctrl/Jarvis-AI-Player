# ZMF MindCraft — V0.3.0 “One Block Universe: The Evolution of Existence”

Developer: **ZMF Technologies** · Founder: Zachary Froelicher · Development: Claude Code

A native iOS app (Swift/SwiftUI, arm64) that runs several autonomous AI Minecraft Java Edition players
on one iPhone. Each AI player is a real multiplayer client: it signs in with its own Microsoft account,
connects to a real server and plays through the normal game protocol. Decisions come from a language
model running **on the phone** (llama.cpp with Metal). No paid AI API and no external AI computer are
needed.

**V0.2.0** adds the **ONE BLOCK EARTH — SEASON 1** preset: five cooperative AI players start on one
regenerating block in a void world on a real Minecraft 26.4 server. They mine, farm, craft and trade
their way through 14 phases and the ages of history, and rebuild real places on Earth at 1 block = 1 m
in strict survival. Every block, item and coin is decided by the server. The V0.1.0 Lifesteal season is
still there.

**V0.3.0** adds **ONE BLOCK UNIVERSE — SEASON 1** next to the two earlier presets (both kept, saves
migrated with a backup first):

- **Universal Chronos**: requested speeds per subsystem (world, construction, AI, citizens) from 0× to
  100×, applied with vanilla `/tick` over RCON on a server you administer, with the achieved rate
  measured and shown next to the request. Held at 1× while a human is online; auto-throttled when the
  server can't keep up; re-applied after a server crash. Faster never means free: every block still
  comes from an inventory.
- **LifeDNA families and Civilization Citizens**: households by consent, child citizens welcomed only
  with a free bed and a real food reserve, life stages on server days, a multi-generation family tree,
  citizens shown as vanilla mannequins (Tier A) or kept as records (Tier B/C), counted separately from
  the AI accounts.
- **The Moon test region** (Class C modelled terrain at 1 block = 1 m from NASA values), StarTravel
  launches, space suits and oxygen, habitat verification and colony stages that advance only on server
  evidence. Every other body is a catalog entry in the Cosmos atlas (classes A–D, sources listed).
- **Build While I'm at Work** with a Return Home report that lists gaps instead of inventing activity.
- **ZMF Civilization Runtime** for Windows (`ZMF-CivilizationRuntime.exe`): the same engine on a PC that
  stays on, controlled from the iPhone over an encrypted, paired link.
- iOS: a Universe tab, tailor studio and outfit sync, RCON tools, backups with confirmed restore.

> Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.

## What is in this repository

| Path | What it is |
|---|---|
| `engine/` | **MindCraft Mobile**: the Node.js engine embedded in the app (nodejs-mobile, Node 18, `--jitless`). Mineflayer clients, the validated skill registry (MindCraft skills), agents, memory (PlayerDNA), Lifesteal tracking from server data, Chronos scheduling, world map, POV feed. |
| `engine/compat/pins.json` | Exact commits of the open upstream Minecraft 26.4 pull requests the engine runs on. |
| `ios/` | The SwiftUI app: loopback bridge to the engine, Keychain token storage, llama.cpp inference shim, SceneKit POV renderer, AVFoundation Recording Studio, 14 screens, XCTest suites. |
| `server/` | **One Block Earth server side**: datapack generator (`tools/build-datapack.mjs`), resource pack, Earth blueprint generator, Linux and Windows installers, packaging, and the tests that run against the official 26.4 server. |
| `content/` | Game content as data: One Block phases, ages and tracks, clothing, currencies, farms, Earth regions and blueprints, the InfiniteHarvest fact table (generated from the official 26.4 data). |
| `tools/content-gen/` | Scripts that generate the ages, farm and wardrobe content files. |
| `.github/workflows/` | `build-ios.yml` (engine tests, simulator tests, **`ZMFMindCraft-V0.3.0.ipa`**), `build-universe-server.yml` (datapack, packages, MegaMod jar, Fabric boot), `build-universe-client.yml`, `build-windows-runtime.yml` (`ZMF-CivilizationRuntime.exe`, self-tested on Windows), `integration-tests.yml` (official 26.4 server) and `release.yml`. |
| `docs/` | Installation, Microsoft sign-in, compatibility and the V0.2.0 upstream audit, architecture, performance, known limitations, acceptance tests (V0.1.0, V0.2.0 and V0.3.0), release notes, roadmap, human players. |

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
- **Strict survival, server-authoritative.** One Block regeneration, phases, ages, recipes, clothing and
  coins live in the datapack on the server. The app reads them; it never edits the world. Farms count as
  working only after they are seen producing, and Earth blocks count only when a player placed them from
  its own inventory and the world still shows them.
- **Honest status.** What has and has not been tested is in
  [docs/ACCEPTANCE_TESTS_V0.3.0.md](docs/ACCEPTANCE_TESTS_V0.3.0.md) (earlier:
  [V0.2.0](docs/ACCEPTANCE_TESTS_V0.2.0.md), [V0.1.0](docs/ACCEPTANCE_TESTS.md)). No physical iPhone
  has run this build yet, and no real Microsoft account has been used in testing.

## Build

CI builds everything on `macos-15`. To build locally on a Mac with Xcode 16:

```bash
cd engine && bash scripts/vendor-compat.sh && npm ci && npm test && cd ..
bash ios/scripts/prepare-deps.sh          # nodejs-mobile, llama.cpp xcframework, engine bundle
cd ios && xcodegen generate && open ZMFMindCraft.xcodeproj
```

Installing on an iPhone: [docs/INSTALL.md](docs/INSTALL.md). Setting up a One Block Earth server:
[server/docs/SERVER.md](server/docs/SERVER.md) or the Linux/Windows installers
([server/docs/INSTALLER.md](server/docs/INSTALLER.md)).

The server side builds without a Mac:

```bash
node server/test/fetch-server.mjs 26.4 server/test/.cache          # official jar, SHA-1 checked
(cd server/test/.cache && java -DbundlerMainClass=net.minecraft.data.Main -jar server-26.4.jar --reports --server --output gen)
ZMF_MC_REPORTS=server/test/.cache/gen node server/tools/package.mjs  # all server/client/installer zips
```

## Licences

ZMF code: all rights reserved by ZMF Technologies unless stated otherwise. Bundled third-party code
keeps its own licence: MindCraft (MIT), PrismarineJS packages (MIT), nodejs-mobile (MIT and Node.js
licences), llama.cpp/ggml (MIT). Earth elevation: Terrain Tiles (Mapzen/Tilezen) on AWS Open Data, with
the attribution kept in every blueprint. The engine bundle carries `THIRD_PARTY_NOTICES.md`. No Mojang game
assets are included (the server jar is downloaded from Mojang by the installer, never bundled). Downloadable models have their own licences, which you must accept in the app.

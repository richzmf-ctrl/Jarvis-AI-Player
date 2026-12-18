# Compatibility

| Component | Version | Status |
|---|---|---|
| Minecraft: Java Edition | **26.4** | Built and tested (compile, unit tests, 8 in-game GameTests on a real 26.4 server) |
| Minecraft 26.4.x patches | 26.4.1 … | Declared compatible by `fabric.mod.json` (`~26.4`); **not tested**. The launcher marks these "untested" and asks before using them |
| Other 26.x (26.1–26.3, 26.5+) | — | **Unsupported.** The launcher refuses them until a runtime is built for them |
| Java | 25 (Mojang's `java-runtime-epsilon` for 26.4) | The official launcher provides it for the game. The app bundles its own Java 25 runtime for the launcher UI |
| Fabric Loader | 0.20.1 | Required ≥ 0.20.1 |
| Fabric API | 0.169.4+26.4 | Bundled (Apache-2.0) |
| Windows | 10 / 11, x64 | Launcher integration is Windows-only. The runtime mod works on any OS through a Fabric launcher |

## Version adapter
**Minecraft Versions** in the launcher reads Mojang's version manifest, each version's required Java and Fabric's loader and API metadata live. It then classifies each 26.x release:
- **Supported**: a runtime exists and was tested.
- **Untested patch**: same minor line; allowed after confirmation.
- **Unsupported**: no runtime; can't be selected.

Newer Minecraft versions are never assumed compatible.

## Other mods
**Mod Manager** reads each mod's `fabric.mod.json` and flags mods whose `minecraft` dependency doesn't match the selected version. Shader packs need Iris for 26.4, which is not bundled.

## Multiplayer
Vanilla and modded servers work as usual. Marvel features only work where the server also runs the ZMF Marvel Runtime and allows `/marvel`. There are no anti-cheat bypasses, fake permissions or ban evasion. AI players are server-side entities and never use or need Minecraft accounts.

## Saves
Universe data is stored per world in `saves/<world>/zmf_marvel/universe.json`. It has a checksum, atomic writes and 5 rotating backups. A damaged file is quarantined and never overwritten, and saves from a newer schema are refused rather than downgraded. V0.1.0 (schema 1) saves are migrated automatically.

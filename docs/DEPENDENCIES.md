# Security & dependency manifest

## Runtime dependencies (all Apple system frameworks — no third-party code in the app)
SwiftUI, UIKit, Foundation, Network, Compression (zlib/DEFLATE), CryptoKit (MD5 for offline UUIDs, SHA-256/512),
SQLite3 (libsqlite3), AVFoundation/VideoToolbox (H.264), AVKit, Speech (on-device only), SceneKit, Charts, Photos, Security (Keychain).

**Mineflayer: not used, directly or indirectly.** No JavaScript runtime, no Node, no PrismarineJS code.
**No cloud AI / inference services.** No telemetry, analytics or ads SDKs.

## Bundled data
| File | Source | License |
|---|---|---|
| `JARVISiOS/Resources/blocks-1.21.4.tsv` | Block-state table derived from PrismarineJS/minecraft-data `pc/1.21.4/blocks.json` (data only) | MIT |
| Packet IDs in `Protocol769.swift` | Cross-checked against the same project's 1.21.4 protocol tables (data only) | MIT |
| App icon / logo | Original, generated for this project | Project-owned |

No Mojang/Microsoft assets, textures or binaries are bundled.

## Network endpoints the app can contact (only on your action)
Minecraft servers you add · `api.modrinth.com` and Modrinth CDN (mod search/download) · model URLs you enter.

## Build-time only (CI / developer machine — not in the app)
| Tool | Version | Use |
|---|---|---|
| Xcode | 16.x (latest on `macos-15` runner) | compile |
| XcodeGen | latest Homebrew | generate `.xcodeproj` from `project.yml` |
| Temurin JDK | 21 | CI Minecraft server, Bridge build |
| Minecraft server | 1.21.4 (Mojang) | CI integration test only |
| Gradle | 8.10.2 | Bridge build |
| Paper API | 1.21.4-R0.1-SNAPSHOT (compileOnly) | Bridge plugin |
| GitHub actions | checkout@v4, setup-java@v4, upload/download-artifact@v4, gradle/actions/setup-gradle@v4 | CI |

## Security notes
- Tokens (future YouTube/Microsoft auth) go to Keychain (`AfterFirstUnlockThisDeviceOnly`).
- Downloaded mods are hash-verified (SHA-512 vs Modrinth) and never executed on iOS.
- Offline-mode servers are inherently trusting; protect them with whitelists. Generated whitelists include the AI players' offline UUIDs.

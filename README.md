<p align="center"><img src="Branding/JARVIS-AppIcon-1024.png" width="180"></p>

# J.A.R.V.I.S. AI — Minecraft SMP Studio
**V0.1.0 — The AI Player Origins Update** · native SwiftUI iOS app for iPhone 16 Pro

Create up to 20 JARVIS AI Minecraft players with their own personalities, memories, voices and skins;
connect them to a real Minecraft Java 1.21.4 server with an original native Swift protocol engine
(**JARVIS Player Engine V1 — no Mineflayer**); record their sessions; and auto-edit those recordings into
YouTube-ready episodes — all on the iPhone, with **no cloud AI**.

## Get the IPA (no Mac needed)
The IPA is compiled by GitHub Actions on a macOS runner (Xcode 16), because Apple's toolchain only runs on macOS.
Every push builds, tests and publishes it:

1. Open this repo's **Releases → v0.1.0** (pre-release) on your iPhone.
2. Download `JARVIS-Minecraft-SMP-Studio-V0.1.0.ipa`.
3. In **Signulous**, upload/import the IPA, sign it with your certificate, install.

Details: [docs/INSTALL.md](docs/INSTALL.md). The IPA contains a compiled arm64 `JARVIS.app` (unsigned; Signulous signs it).

## What's in here
| Path | What |
|---|---|
| `JARVISiOS/Sources/*` | App source, one folder per module (JavaProtocol, PlayerEngine, WorldEngine, NavigationEngine, GameplayPlanner, …) |
| `JARVISiOS/Tests` | Unit tests + live integration test against a real Minecraft 1.21.4 server |
| `project.yml` | XcodeGen spec → `JARVIS.xcodeproj` (`xcodegen generate`) |
| `.github/workflows/build-ipa.yml` | macOS CI: tests, device build, IPA packaging, release |
| `bridge/JARVISAIPlayerBridge` | JARVIS AI Player Bridge – Paper 1.21.4 server plugin (source; CI compiles it) |
| `Branding/` | App logo |
| `docs/` | Install guide, feature status, compatibility, limitations, dependency manifest |

**Honest status of every feature:** [docs/FEATURE_STATUS.md](docs/FEATURE_STATUS.md) (also inside the app: More › Feature Status).

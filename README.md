# Minecraft: Marvel AI V0.1.2 - Multiverse

by **ZMF Technologies**

An iOS/iPadOS Minecraft: Java Edition launcher (a fork of Zenith Launcher v1.0.3, GPL-3.0) with
**ZMF LivingPlayer AI**, an on-device AI that plays as *your own* player through normal input. It
gathers, crafts, smelts, fights, eats, builds, and works towards Avengers hero loadouts.
No paid API, no account apart from your own Minecraft account, and no server or computer needed.

It also ships the **ZMF Marvel Runtime** (powers, Power Cores, AI SMP with five autonomous AI
players that mine to diamonds and become heroes or villains) and the **ZMF Multiverse** addon
(original universes, a 1:1 Earth-Prime, real-gravity planets, decision timelines, server clones).

**Download:** [Releases, marvel-ai-v0.1.2](https://github.com/richzmf-ctrl/Jarvis-AI-Player/releases/tag/marvel-ai-v0.1.2)
(`Minecraft-Marvel-AI-V0.1.2.ipa`, built by GitHub Actions). Read
[docs/INSTALLATION.md](docs/INSTALLATION.md) first: the IPA must be signed for your device and needs JIT.

## Repository layout
| Path | Contents |
|---|---|
| `launcher-ios/` | The iOS launcher (Objective-C). The Marvel AI dashboard is in `Natives/zmf/`. |
| `engines/` | Pure-Java AI engines: LivingPlayer, ActionDNA (pathfinding), ItemDNA, PowerDNA, HeroDNA, ArchitectureDNA, MemoryDNA, ModDNA, SurvivalDNA, PromptDNA |
| `minecraft-ai-mod/` | ZMF Marvel Runtime: Fabric mod for Minecraft 26.4.1 (LivingPlayer AI, powers, AI SMP) |
| `multiverse-addon/` | ZMF Multiverse addon mod (see docs/MULTIVERSE-GUIDE.md) |
| `presets/avengers/` | Six hero presets (JSON) |
| `blueprints/` | Building blueprints incl. six hero headquarters |
| `tests/` | Engine unit tests, the in-game acceptance results, and the report generator |
| `.github/workflows/build.yml` | Builds the jar, presets zip, IPA and TrollStore tIPA, and publishes the release |

## Build
```sh
./gradlew build                                   # engines + tests + mod jar (JDK 25)
xvfb-run ./gradlew :minecraft-ai-mod:runAutotest012     # AI progression suite
xvfb-run ./gradlew :multiverse-addon:multiverseTest     # Multiverse suite
```
The IPA is built on macOS by CI (`launcher-ios`, `gmake package PLATFORM=2`).

See [CHANGELOG.md](CHANGELOG.md), [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md),
[LICENSES.md](LICENSES.md), and the TEST-REPORT.md attached to each release.

Not affiliated with Mojang, Microsoft or Marvel. No Minecraft game files are distributed.

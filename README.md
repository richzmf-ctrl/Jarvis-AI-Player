<p align="center"><img src="branding/logo-800.png" alt="Minecraft: Marvel AI" width="640"></p>

# Minecraft: Marvel AI — Windows Edition V0.1.1
**Avengers Evolved: Definitive Edition** · ZMF Technologies

A Windows launcher plus a Fabric mod for **real Minecraft: Java Edition 26.4**. You get:
- AI SMPs with autonomous, player-like AI friends and family;
- 30 permanent superpowers and 11 hero identities;
- the Sacrifice Chamber and the XP Reactor;
- God Emperor Doom.

You play with your own Microsoft account through the official Minecraft Launcher. No Minecraft files are included.

<p align="center"><img src="docs/screenshots/home.png" width="720" alt="Launcher home"></p>

## Downloads
Builds come from GitHub Actions (**Windows build** workflow):
- `Minecraft-Marvel-AI-V0.1.1-Windows-x64-Setup.exe`: per-user installer with a bundled Java 25 runtime.
- `Minecraft-Marvel-AI-V0.1.1-Windows-x64-Portable.zip`: unzip and run.
- `ZMF-Marvel-Runtime-V0.1.1.jar`: the mod on its own, for Prism, the Fabric installer or servers.
- `SHA256SUMS.txt` and the guides below.

Tagged versions (`v0.1.1`) are also published as GitHub Releases. The exe files are **not code-signed**, so SmartScreen will warn. See [INSTALLATION.md](docs/INSTALLATION.md).

## Guides
[Installation](docs/INSTALLATION.md) · [Compatibility](docs/COMPATIBILITY.md) · [AI SMP](docs/AI-SMP-GUIDE.md) · [Powers](docs/POWER-GUIDE.md) · [Performance](docs/PERFORMANCE-GUIDE.md) · [Test report](docs/TEST-REPORT.md) · [Licenses](docs/LICENSES.md) · [Changelog](CHANGELOG.md)

## In game
| Key | Action |
|---|---|
| K | Power Command Center (powers, effects, heroes, cores, AI) |
| V / R | Radial power wheel / use selected power |
| J | AI Controller (6 control modes, natural-language commands) |
| G | Toggle Autonomous / emergency manual takeover (any movement key also takes over) |
| B | Toggle Marvel HUD |

`/marvel` covers: status, sacrifice, xp, power, effect, hero, doom, mode, rule, control, ask, ai, observe, build, history, collect, collection, save and export.

## Repository layout
| Path | What |
|---|---|
| `engines/` | Plain-Java ZMF engines: economy, powers, brain, language, universe persistence, architecture, dialogue. Unit-tested |
| `presets/` | Data: 30 powers, 11 heroes, economy, 13 effects, 7 SMP templates |
| `marvel-runtime/` | Fabric mod `zmf_marvel` (server + client); `src/gametest` holds the in-game tests |
| `launcher-windows/` | Java Swing launcher (22 sections) |
| `installer/` | NSIS scripts for the app exe and Setup.exe |
| `scripts/package-windows.sh` | Packaging: jlink runtime, NSIS, portable zip, checksums |
| `.github/workflows/windows-build.yml` | CI: tests and GameTests on Linux, Windows packaging, releases on tags |
| `branding/` | Original logo and emblem (SVG, PNG, ICO) |

## Building
Requires JDK 25. Run:
```
./gradlew build                          # engines + runtime jar + launcher, with unit tests
./gradlew :marvel-runtime:runGametest    # in-game tests on a real 26.4 server
./gradlew :launcher-windows:stageApp     # app folder
./scripts/package-windows.sh             # needs NSIS; BUNDLE_JRE=1 on Windows bundles Java
```

## Status
V0.1.1 is a first playable milestone. The [test report](docs/TEST-REPORT.md) lists exactly what is verified, what is only implemented, and what is not done yet. Not done yet:
- custom 3D armor models;
- voice;
- offline simulation;
- lifesteal heart rules;
- the launcher's own Microsoft sign-in (the official launcher is used instead);
- any Windows or GT 1030 benchmark.

Unofficial fan project. Not affiliated with Mojang, Microsoft or Marvel. See [LICENSES.md](docs/LICENSES.md).

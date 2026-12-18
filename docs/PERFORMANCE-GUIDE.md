# Performance Guide

Target PC: Dell OptiPlex, Intel Core i7 (up to 3.9 GHz), **NVIDIA GeForce GT 1030**, 16 GB RAM, 512 GB SSD.

> **No frame rates are claimed.** This release has not been benchmarked on a GT 1030 or on any Windows PC. The presets were chosen to reduce load; measure your own results with F3.

## Presets (Launcher → Performance Center)
| Preset | Java heap | Render / sim distance | Particles | Shadows | FPS cap | Max AI | AI radius | AI think interval | Effects density |
|---|---|---|---|---|---|---|---|---|---|
| Potato | 2 GB | 6 / 5 | minimal | off | 60 | 3 | 96 | 80 ticks | ×0.25 |
| **Performance** (recommended for 16 GB / GT 1030) | 3 GB | 8 / 6 | decreased | off | 60 | 5 | 96 | 40 ticks | ×0.6 |
| Balanced | 4 GB | 10 / 8 | decreased | on | 75 | 8 | 96 | 40 ticks | ×1.0 |
| Cinematic | 5 GB | 12 / 8 | all | on | 120 | 10 | 128 | 40 ticks | ×1.5 |
| Hollywood Ultra | 6 GB | 16 / 10 | all | on | unlimited | 12 | 160 | 32 ticks | ×2.0 |

Applying a preset really changes all of these:
- the `-Xmx` and G1 GC arguments of the official-launcher profile;
- the preset-controlled keys in the instance's `options.txt` (other options are kept);
- `zmf-marvel/runtime.json`, which the runtime reads at start for effect density, population cap, AI radius and AI think interval.

## Where the CPU goes
- **AI players**: each one thinks every *think interval* and acts every tick only while it's inside the simulation radius of a player. Distant AI players pause completely.
- **Local language model (optional)**: one shared llama.cpp process for all characters, one request in flight at a time, and a 60 s back-off when it fails. Leave it off on the GT 1030 PC unless you want AI dialogue. Gameplay doesn't need it.
- **Effects**: particle counts scale with the preset; cinematics can be shortened with `/marvel rule cinematics false`.

## Monitoring
- **F3**: FPS, memory, CPU, entity counts (Minecraft's own debug screen).
- `/marvel status`: server tick time in ms, AI characters alive and simulated, simulation radius, think interval.
- Launcher → Performance Center: installed and free RAM, CPU load, free disk, storage report.

## Tips for the GT 1030
Use Performance or Potato. Don't use shader packs. Keep the population at 5 or fewer. Close browsers while playing. Make sure the PC is using the GT 1030 and not the integrated graphics (NVIDIA Control Panel → Manage 3D settings → `javaw.exe`).

## Storage
Shared Minecraft assets stay in the official launcher's `.minecraft`. The app adds about 300 MB (launcher, mods and a trimmed Java runtime). World backups are zip files with a per-world retention limit (Settings, default 5). Cleanup only deletes old logs and crash reports, never worlds.

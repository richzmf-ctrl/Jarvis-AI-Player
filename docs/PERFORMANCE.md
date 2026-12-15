# Performance report — V0.2.0

**Status: still no physical-device measurements.** V0.2.0 adds a repeatable host benchmark of the engine
against the official Minecraft 26.4 server (Test O). It measures the Node engine on a Linux machine
(Intel(R) Xeon(R) Processor @ 2.30GHz, 4 cores, 16 GB, Node v22.23.5). It does **not** measure an iPhone's
memory limit, heat, battery, the on-device model or SceneKit frame rates.

Run it yourself: `ZMF_MC_SERVER_JAR=… ZMF_ACCEPT_MINECRAFT_EULA=1 node --jitless --expose-gc server/test/benchmark.mjs`.
Raw results: `docs/evidence/benchmark-host-jitless-v0.2.0.json` and `benchmark-host-v0.2.0.json`.

Setup: generated-terrain 26.4 world (so meshes are realistic), view distance 4, offline-mode test server on
127.0.0.1, AI decision-making idle (no model loaded), 20 s steady state per step.

### `--jitless` (how JavaScript runs on iOS)

| AI clients | Engine RSS (MB) | Above baseline (MB) | Event-loop delay p99 / max (ms)* | Chat round trip p50 (ms) | POV mesh ECO / BALANCED / QUALITY / CINEMATIC (ms) |
|---|---|---|---|---|---|
| 1 | 127.1 | 69 | 4.9 / 20.2 | 3.2 | 4.3 / 19.9 / 69.7 / 121 |
| 3 | 158.3 | 100.2 | 3.2 / 18.9 | 3.5 | 4.3 / 20.3 / 72.6 / 123.9 |
| 5 | 189.9 | 131.8 | 6.9 / 26.8 | 3.5 | 4.3 / 19.8 / 71.7 / 125.1 |

### With JIT (desktop engine, for comparison)

| AI clients | Engine RSS (MB) | Above baseline (MB) | Event-loop delay p99 / max (ms)* | Chat round trip p50 (ms) | POV mesh ECO / BALANCED / QUALITY / CINEMATIC (ms) |
|---|---|---|---|---|---|
| 1 | 148.9 | 83.1 | 1.1 / 13.2 | 3.5 | 1.4 / 5.7 / 10.8 / 16.8 |
| 3 | 184.3 | 118.6 | 1.0 / 12.9 | 3 | 0.7 / 2.5 / 9.6 / 17.2 |
| 5 | 220 | 154.3 | 1.2 / 12.7 | 2.8 | 0.6 / 2.4 / 9.3 / 16 |

\* p99 is shown above the monitor's 10 ms sampling resolution; max is the raw worst case.

What this shows:

- Each extra AI client costs about **15–16 MB** of engine memory on top of about 70 MB for the first one
  (≈130 MB above baseline with five). The on-device model is separate and much larger (≈1.1 GB for a 1.5B Q4 model).
- Connection, chunk and chat handling stay light with five clients; the event loop is not saturated.
- **POV mesh building was the expensive part** under `--jitless`: 405 ms for a Cinematic mesh in the first
  measurement, which would stall all five clients' physics. V0.2.0 now reads chunk sections directly and
  skips empty ones (≈3.3× faster, byte-identical output) and builds the mesh in 8 ms slices so physics
  keeps running. Cinematic and Quality meshes still cost 70–125 ms of CPU each on this host, so they are
  rebuilt only when the player has moved a quarter of the radius.

Not measured: thermal state, tokens per second of real models, SceneKit fps, recording. These need an
iPhone (steps below).

# Device performance report — V0.1.0 (still applies)

**Status: no physical-device measurements exist yet.** This build has been compiled for arm64 and tested
in the iOS Simulator on a CI Mac only. Nothing here claims that five players run well on an iPhone.

## What was measured (not on an iPhone)

| Measurement | Environment | Result |
|---|---|---|
| Engine test suite (31 tests incl. 5-client 26.4 loopback integration) | Linux x64, Node 18.20.4 `--jitless` | 31/31 pass, ≈11.5 s |
| Pruned engine bundle size | `engine/scripts/bundle-ios.sh` | ≈50 MB |
| Grammar-constrained generation (tiny random-weight model, CPU) | Linux x64 | Valid decision JSON every time (6/6). The speed of a random 16M-parameter model says nothing about real models. |

## What to expect, and how to measure it

Reasoning, not measurement: an iPhone 16 Pro has 8 GB of RAM, and iOS limits each app to part of that.
A 1.5B Q4_K_M model (≈1.1 GB) plus five mineflayer clients with view distance 6 should fit. 3B models
are borderline. Inference is shared: with five agents, each agent thinks less often. The scheduler
spaces routine planning and, at *serious* or *critical* thermal state, runs only urgent work.

To produce the real report on a device, run a session and note these from **Diagnostics** and
**Dashboard**:

1. Tokens/s from Model Manager → *Test generation*, for each model.
2. Engine RSS (Dashboard → Device) with 1, 3 and 5 players connected.
3. Thermal state after 10, 30 and 60 minutes.
4. Average decision latency (Diagnostics → Inference → `avgMs`).
5. Any memory terminations (the app restarts and Diagnostics logs show a fresh engine start).

Recommended starting settings: 1.5B Q4 model, context 4096, view distance 6, reasoning ×1.5, POV 8 Hz.

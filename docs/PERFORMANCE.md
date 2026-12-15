# Device performance report — V0.1.0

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

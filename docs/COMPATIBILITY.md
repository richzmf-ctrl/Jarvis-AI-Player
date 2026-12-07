# Compatibility matrix

| Target | Status pings | AI players join | Notes |
|---|---|---|---|
| Vanilla Java 1.21.4, online-mode=false | ✅ | ✅ (CI-tested) | |
| Paper / Purpur / Fabric / NeoForge 1.21.4, offline | ✅ | ✅ expected | Mods requiring a client mod may reject the AI client |
| Any Java version ≠ 1.21.4 | ✅ | ❌ | Add ViaVersion (+ViaBackwards) on the server |
| Online-mode Java servers (Realms, public servers) | ✅ | ❌ | Microsoft auth not implemented; never bypassed |
| Java + Geyser/Floodgate crossplay | ✅ Java + Bedrock ports | ✅ on the Java port | Bedrock friends join via Geyser |
| Bedrock Dedicated Server / Realms | ✅ (RakNet ping) | ❌ | |
| Velocity/BungeeCord proxy (offline) | ✅ | ✅ expected | Untested |

| Device | Status |
|---|---|
| iPhone 16 Pro, iOS 17/18 | Target device, not yet tested on hardware |
| Other arm64 iPhones, iOS 17+ | Should run; limits adapt to measured thermal/memory |
| iOS Simulator (CI) | Unit + live-server integration tests |

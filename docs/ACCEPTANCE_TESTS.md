# Acceptance tests — V0.1.0

Each check is marked **passed**, **failed** or **untested**, with the environment it ran in.

- *Loopback* means the engine's integration test against a TEST-ONLY Minecraft 26.4 (protocol 778)
  server that the test suite starts on 127.0.0.1 (`engine/test/fixtures/loopbackServer.js`, built on
  node-minecraft-protocol's server). It runs in **offline mode**, which is used only inside that test.
  It proves the protocol and engine paths. It is **not** a real server and **not** a real Microsoft account.
- *Simulator* means XCTest in the iOS Simulator on a GitHub-hosted Mac.
- **No physical iPhone has run this build.** Nothing below is a device result.

## Stage A — Core connection
| Check | Result | Evidence |
|---|---|---|
| Enter a real server address | passed (UI + engine) / untested against a real server | Servers screen → `servers.save`; simulator test saves a server and probes it |
| Detect its version | passed (protocol-number detection, unit tests) / untested live | `compat.test.js`; `servers.probe` in simulator test (offline server correctly reported offline) |
| Authenticate a legitimate Minecraft account | **untested** | Device-code flow, entitlement check, duplicate rejection and expiry detection are unit-tested with a fake Microsoft service (`accounts.test.js`). No real account was available. |
| Connect and spawn one virtual client | passed (loopback) / untested live | 26.4 login → configuration → play → spawn |
| Receive actual world chunks | passed (loopback) / untested live | 9 chunk columns loaded per client; blocks resolved (grass, oak log) |
| Move and interact with the real world | movement passed (loopback); interaction **untested** | `goToCoordinates` pathfinding moved each client to its own target; block breaking/placing was not exercised |

## Stage B — Autonomous gameplay
| Check | Result | Evidence |
|---|---|---|
| Load a local AI model | passed (shim + llama.cpp on Linux host) / untested on device | `ios/NativeTests/llm`: GGUF load, chat template, grammar-constrained generation |
| Generate valid gameplay objectives | passed (format + validation) | 6/6 grammar-constrained outputs parse and pass `validateAction`. A random-weight model was used, so this checks validity, not quality. |
| Gather wood | **untested** | Skill implemented on MindCraft `collectBlock`; the loopback server does not simulate block breaking or item drops |
| Craft tools | **untested** | Same reason (no crafting window on the test server) |
| Collect food | **untested** | Same reason |
| Build a basic shelter | **untested** | Same reason |
| Maintain memories | passed (unit + loopback) | `playerDNA.test.js`; conversation stored in memory during the loopback test |

## Stage C — Multiplayer
| Check | Result | Evidence |
|---|---|---|
| Authenticate five unique accounts | **untested** with real accounts; duplicate rejection passed (fake auth) | `accounts.test.js` |
| Connect five virtual clients | passed (loopback) | Five 26.4 clients, spaced logins |
| Maintain independent positions and inventories | positions passed (loopback); inventories **untested** | Five distinct final positions |
| Communicate in game | passed (loopback) | Human chat → AI reply through the inference path, delivered as a `chat_message` packet |
| Execute independent objectives | passed (loopback, movement objectives) | Five concurrent `goToCoordinates` actions |

## Stage D — Lifesteal
| Check | Result | Evidence |
|---|---|---|
| Launch Season 1 | passed (loopback) | All launch steps (permission, online, version, accounts, capacity, login, agents) |
| Connect all five founding players | passed (loopback) | |
| Verify server-side Lifesteal events | passed (simulated server packets on loopback) / untested with a real plugin | Max-health attribute changes and translated death messages from the server |
| Track confirmed hearts and eliminations | passed (loopback + unit) | Heart counts from `generic.max_health`; kill de-duplication across clients; elimination on ban kick |
| Save the season journal | passed | JSONL journal written and read back; recap generated |

## Stage E — Rendering
| Check | Result | Evidence |
|---|---|---|
| Display a real server-derived POV | engine side passed (loopback); renderer geometry passed (simulator); on-screen **untested** | `pov.mesh`/`pov.frame` from the bot's real world state; `POVMeshTests` |
| Switch between player cameras | **untested** (implemented: Live POV picker → `pov.select`) | |
| Record gameplay | **untested** (implemented: AVAssetWriter H.264) | |
| Export a valid MP4 | **untested** (implemented: clip and recap export via AVAssetExportSession) | |

## Stage F — Human player
| Check | Result | Evidence |
|---|---|---|
| A real Minecraft player joins the same server | **untested** | Needs a real server and a human |
| Interaction between human and AI players | passed (loopback, scripted model) / untested live | Human chat is given priority and answered |

## Stage G — Distribution
| Check | Result | Evidence |
|---|---|---|
| Compile the iOS project | see `reports/BUILD_REPORT.md` of the latest CI run | |
| Produce the IPA | see CI artifact `ZMFMindCraft-V0.1.0-ipa` | |
| Document signing and installation | passed | [INSTALL.md](INSTALL.md) |
| Verify runtime limitations | documented; device verification **untested** | [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md) |

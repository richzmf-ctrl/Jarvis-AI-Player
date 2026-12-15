# Acceptance tests — V0.2.0 “One Block Earth”

Every test is marked **passed**, **failed** or **untested**. Where a test has several parts, each part
is marked separately and the overall mark is the weakest part.

How these were run:

- **Official server** means `server/test/oneblock.real.test.mjs` against the official Minecraft Java
  **26.4** dedicated server (downloaded from Mojang, SHA-1 checked) with the ZMF datapack, and five
  mineflayer clients using the engine's pinned 26.4 forks. Test fixtures, labelled in each result: the
  server runs in **offline mode on 127.0.0.1** because no Microsoft accounts exist in this environment,
  and some steps use console commands (`give` for materials, `tp`, a glass work platform, setting the
  block counter) so a test takes minutes instead of hours. Machine evidence: `reports/real-server-tests.json`.
- **Simulator** means XCTest in the iOS Simulator on GitHub's macOS runner (`build-ios.yml`).
- **Host benchmark** means `server/test/benchmark.mjs` on a Linux machine, not an iPhone.
- **No physical iPhone and no real Microsoft account were used for anything below.**

## Summary

| Test | Overall | Why not higher |
|---|---|---|
| A. Genuine server connection | **untested** | No real Microsoft account; the official 26.4 server part passed with offline-mode test clients |
| B. One Block world | **passed** | — |
| C. Multiplayer launch | **untested** | Five clients and independent state passed; the clients were not signed-in Microsoft accounts |
| D. Survival | **untested** | Wood and tools passed; eating food and building a shelter were not run on the server |
| E. Renewable production | **passed** | Materials were console fixtures; picking up generator output is untested |
| F. Resource intelligence | **passed** | — |
| G. Earth construction | **passed** | Small patch (18 blocks) with fixtures; no full region |
| H. Historical progression | **passed** | — |
| I. Clothing | **untested** | Craft, wear and AI-to-AI sync passed; storing/switching outfits and human clients untested |
| J. Economy | **untested** | Minting and a conserved payment passed; purchases and wages untested on the server |
| K. Rendering | **failed** | Clothing is not drawn in the POV; real-data meshes passed; on-device display untested |
| L. Recording | **untested** | No device |
| M. Persistence | **passed** | Server and engine sides both tested; on-device restore untested |
| N. Regression (Lifesteal) | **passed** | With a 26.4 loopback server; a real Lifesteal plugin is untested |
| O. Performance | **untested** | Host benchmark done for 1/3/5 clients; no iPhone measurements |

## Details

### A — Genuine server connection
| Part | Result | Evidence |
|---|---|---|
| Authenticate an authorized Minecraft account | **untested** | No Microsoft account is available here. The device-code flow and entitlement check are unit-tested against a fake Microsoft service (V0.1.0). |
| Connect to a real 26.4 server | passed (official server, offline-mode test clients) | `C.five-clients`: five clients joined the official 26.4 server (protocol 778) |

### B — One Block world
| Part | Result | Evidence |
|---|---|---|
| Genuine void world, only the source block | passed | `B.void-world` |
| Regenerating block | passed | `B.regenerating-block`: 12 breaks, server-placed opening sequence in order, logs picked up, server counter 12 |
| Void rescue | passed | `B.void-rescue` |
| Phases, requirement-gated | passed | `B.phases` (fixture: block counter set by console) |
| No hidden starter inventory, no creative building | passed | Players spawn empty in survival; the datapack places only the source block |

### C — Multiplayer launch
| Part | Result | Evidence |
|---|---|---|
| Five legitimate (signed-in) players | **untested** | No accounts here |
| Five clients connected | passed (official server, offline mode) | `C.five-clients` |
| Independent gameplay state | passed | Separate inventories, positions and jobs across tests D–M (for example Theo builds, Asher mines, Kai wears a coat) |

### D — Survival
| Part | Result | Evidence |
|---|---|---|
| Acquire wood | passed | `B.regenerating-block` (logs from the One Block) |
| Craft tools | passed | `D.craft-tools`: planks, table, sticks, wooden pickaxe under `limited_crafting`; server confirms tool damage |
| Obtain food | **untested** | Wheat was grown and harvested (`E`), but no player cooked or ate food in the tests |
| Construct shelter | **untested** | The executor builds from inventory (`E`, `G`), but no shelter plan was run on the server |

### E — Renewable production
| Part | Result | Evidence |
|---|---|---|
| Three farms built through survival actions | passed (materials given by console) | Cobblestone generator, tree farm and wheat farm placed block by block from Rowan's inventory; inventory consumption matched the plan |
| Actual production verified | passed | Generator re-formed cobblestone twice; sapling grew into a tree; wheat ripened and was harvested |
| Picking up the generator's cobblestone | **untested** | 0 collected in the recorded run (drops can land by the lava); the test reports it and does not claim it |

### F — Resource intelligence
| Part | Result | Evidence |
|---|---|---|
| Identify shortages | passed | ResourceIQ over the five players' server inventories found 3 shortages for an Earth patch |
| Assign production tasks | passed | Missing-resource check routed dirt to the One Block; the job was assigned to Asher, who mined 32 times until the server gave 3 dirt; completion verified from the inventory |

### G — Earth construction
| Part | Result | Evidence |
|---|---|---|
| Geographically referenced 1:1 test project | passed | New York City, Lower Manhattan blueprint (40.7033, −74.017), true heights from Terrain Tiles: a 3 × 3 column patch, 18 blocks |
| Block placement verified | passed | Server confirmed all 18 blocks; build ledger 18 verified |
| Inventory consumption verified | passed | Each material dropped by exactly the plan's bill |
| Fixtures | — | Glass work platform (never counted), blocks given by console, teleport to the site, forceloaded chunks |

### H — Historical progression
| Part | Result | Evidence |
|---|---|---|
| Transition between stages | passed | Paleolithic → Mesolithic happened on the server only after real crafting statistics (a wooden pickaxe and a campfire) |
| Appropriate recipe availability | passed | Mesolithic hide cloak crafted; Regency tailcoat refused; in `I.clothing` the tailcoat was refused until the Regency age (set by console fixture) |

### I — Clothing
| Part | Result | Evidence |
|---|---|---|
| Craft and equip | passed | `I.clothing`: tailcoat crafted on the server and worn (server item check) |
| Sync to other AI clients | passed | Another client saw the worn item |
| Store outfits, switch garments | **untested** | The wardrobe engine chooses outfits (unit tests); chest storage and switching were not run on the server |
| Sync to human clients | **untested** | No human client in CI (vanilla clients receive the same equipment packets) |

### J — Economy
| Part | Result | Evidence |
|---|---|---|
| Coins only from real metal | passed | `J.economy`: minted from copper nuggets and stamps; a further coin refused for lack of metal |
| Trade without duplication | passed | Payment through a chest; server counts 3 → 0 and 0 → 3 |
| Purchases and wages | **untested** | Job rewards and shop purchases were not run on the server (ledger rules are unit-tested) |

### K — Rendering
| Part | Result | Evidence |
|---|---|---|
| Render real world data | engine side passed; on-device **untested** | Benchmark built POV meshes from a client's real 26.4 world (19,219 visible blocks at radius 40); renderer geometry passes simulator tests |
| Display clothing | **failed** | Not implemented: players are drawn as boxes |
| Switch between live POVs | **untested** | Implemented (Live POV picker); no device |

### L — Recording
| Part | Result | Evidence |
|---|---|---|
| Export a genuine MP4 | **untested** | Implemented (AVAssetWriter); needs a device |

### M — Persistence
| Part | Result | Evidence |
|---|---|---|
| World, counters, age, clothing, coins after a server restart | passed | `M.persistence` |
| Memories, balances, construction progress, jobs, society, farms after an engine restart | passed | `v02.engine.test.js` round trip; memories in V0.1.0 tests |
| V0.1.0 saves migrated without loss | passed | `v02.engine.test.js` (backup + migration) |

### N — Regression (Lifesteal)
| Part | Result | Evidence |
|---|---|---|
| Lifesteal Season 1 still works | passed (26.4 loopback) | `lifesteal.test.js` and the five-client 26.4 loopback season test run in every CI build |
| With a real Lifesteal plugin | **untested** | |

### O — Performance
| Part | Result | Evidence |
|---|---|---|
| 1, 3 and 5 AI players: RAM, latency, rendering | measured on a Linux host only | [PERFORMANCE.md](PERFORMANCE.md): ≈16 MB per extra client, chat round trip ≈3 ms, jitless POV mesh 4–125 ms by profile |
| Thermal conditions | **untested** | Needs a device |
| On an iPhone | **untested** | |


## CI status of the workflows

| Workflow | Last result on this branch |
|---|---|
| `build-ios.yml` | success — Swift compiled, 10/10 simulator tests, unsigned IPA (26.3 MB) |
| `build-server-modpack.yml` | success — official 26.4 data generator, registry audit (items 1686/1686, blocks 1311/1311 with state ranges, entities 163/163; one effect is named `BadLuck` instead of `unluck`), fact table reproducible, all server zips |
| `build-client-pack.yml` | success — resource pack validated, client zips |
| `integration-tests.yml` | success, but the real-server and installer jobs were **skipped**: the repository variable `ZMF_ACCEPT_MINECRAFT_EULA` is not set, so they report untested. The 12/12 real-server result above was run in this development environment, where the EULA was accepted for testing. |
| `release.yml` | Not run (runs on a `v*` tag). |

# Test Report — Minecraft: Marvel AI V0.1.1

Date: 2026-12-18. Environment: Linux build container, OpenJDK 25, Gradle 9.8.2, Fabric Loom 1.19, Minecraft 26.4, Fabric Loader 0.20.1, Fabric API 0.169.4+26.4.
Windows packaging runs in GitHub Actions on `windows-latest` (see the workflow run linked from the release).

## Automated results (run locally, also run by CI)
| Suite | Tests | Result |
|---|---|---|
| `engines` unit tests: presets, economy, ledger, XP math, power rules (one test per power), universe store/backups/migration, brain, watchdog, intent parser, blueprints | 87 | **87 passed** |
| `launcher-windows` unit tests: version rules, Fabric API selection, dependency predicates, presets/options.txt, runtime.json, skin pack, characters, requests, read-only world listing, profile writing | 11 | **11 passed** |
| In-game **GameTests** on a real Minecraft 26.4 server (`./gradlew :marvel-runtime:runGametest`) | 10 | **10 passed** |

GameTests (each boots the real game server with Fabric, the runtime and Fabric API):
1. `sacrifice_removes_real_items_and_credits_exact_cores`: 16 iron leave the inventory → exactly 2.0 cores; dirt untouched; then 64 dirt → 0.25.
2. `sacrifice_ignores_non_sacrificable_items`: sticks are kept and no cores are credited.
3. `xp_reactor_deducts_actual_xp_points`: 250 XP → 10 cores, 50 XP remain; below one unit nothing is taken.
4. `xp_reactor_honours_reserve`: a reserve of 300 points is kept exactly.
5. `unlocking_a_power_spends_cores`: unlock fails without cores; with cores, exactly the cost is spent.
6. `ai_player_gathers_wood_into_its_own_inventory`: an autonomous AI chops a placed oak tree into its own inventory.
7. `ai_player_crafts_its_own_pickaxe_from_logs`: logs are consumed, a crafting table is placed in the world and a pickaxe is crafted.
8. `five_ai_players_coexist_with_independent_inventories`: 5 distinct AI characters stay alive for 200 ticks; only the one given diamonds holds them.
9. `hungry_ai_player_eats_its_own_food`: food level rises and its own beef is consumed.
10. `ai_player_fights_hostile_mob`: an AI kills a husk in an enclosed arena, and the kill is attributed to the AI.

## Fixed during testing (real bugs the in-game tests found)
- The server would not start: 26.4 rejects plain lambda command permission checks → switched to Fabric `PermissionPredicates`.
- The server would not start: 26.4 requires serializable argument types → switched to vanilla `StringArgument`/`IntegerArgument`/`BooleanArgument`.
- The server would not start: 26.4 requires serializable suggestion providers → wrapped them in `SuggestionProviders.serverOnly`.
- Fractional Power Core rounding → fixed-point ledger with 10⁻⁸ precision (unit tests).

## Other verification
- Launcher UI rendered on a virtual display (Xvfb); screenshots in `docs/screenshots/`.
- A trimmed Java 25 runtime (jlink, about 60 MB) runs the launcher (`--self-test`).
- The NSIS app exe and Setup.exe compile with makensis 3.09.

## Acceptance tests (section 36)
Legend:
- **PASS**: verified by an automated test or build in this release.
- **CI**: verified by the GitHub Actions Windows job.
- **CODE**: implemented and compiled, but not exercised by an automated test.
- **NOT VERIFIED**: needs a Windows PC with a Microsoft account, which was unavailable here.
- **PARTIAL** / **NO**: as stated.

| # | Test | Status |
|---|---|---|
| 1 | Windows launcher builds | PASS (local and CI on windows-latest) |
| 2 | EXE installer generated | PASS (CI on windows-latest, bundled Java runtime; bundled runtime ran the launcher self-test) |
| 3 | Portable launcher generated | PASS (CI) |
| 4 | Microsoft authentication remains functional | NOT VERIFIED. By design it is handled entirely by the official Minecraft Launcher; this app never touches credentials |
| 5 | Minecraft 26.4 launches | NOT VERIFIED on Windows. The dedicated/integrated server code path runs 26.4 with the mod in the GameTests; the client jar compiles |
| 6 | Supported versions selectable | PASS (rules unit-tested; live check in Minecraft Versions) |
| 7 | Fabric loads the Marvel runtime | PASS (server side, GameTests) |
| 8 | User can create an AI SMP | CODE (launcher writes next-universe.json, unit-tested; runtime applies it on a new world) |
| 9 | Five AI players simultaneously | PASS (GameTest 8) |
| 10 | Independent inventories | PASS (GameTest 8) |
| 11 | AI independently choose objectives | PASS (GameTests 6, 7, 9, 10 rely on the AI's own objective selection; utility brain unit tests) |
| 12 | Gather resources | PASS (GameTest 6) |
| 13 | Craft tools | PASS (GameTest 7) |
| 14 | Find food | PARTIAL: eating its own food PASS (GameTest 9); hunting is CODE |
| 15 | Construct shelters | CODE (blueprint unit tests; not run in-game) |
| 16 | Fight hostile mobs | PASS (GameTest 10) |
| 17 | Recover from failed tasks | CODE + unit tests (TaskWatchdog) |
| 18 | Communicate through text | CODE |
| 19 | Custom profiles persist | PASS (launcher + store unit tests) |
| 20 | Relationships persist across restarts | PASS (universe store round-trip unit tests) |
| 21 | Autonomous user control | CODE (client; not run, since no display/account here) |
| 22 | Manual takeover immediately | CODE (any movement key or G) |
| 23 | All eleven hero presets selectable | PASS (preset unit tests, launcher Hero Presets) |
| 24 | Switching preserves progression | CODE (hero id only changes; record kept) |
| 25 | RealitySKIN detects armor | CODE |
| 26 | Sacrifices deduct actual resources | PASS (GameTests 1–2) |
| 27 | XP conversion deducts actual experience | PASS (GameTests 3–4) |
| 28 | Power Core balances persist | PASS (store unit tests) |
| 29 | Powers unlock correctly | PASS (GameTest 5, 30 parameterized unit tests) |
| 30 | Flight affects gameplay | CODE |
| 31 | Energy attacks affect gameplay | CODE |
| 32 | Cinematic effects synchronize | CODE (server-side particles, so they reach every client by design) |
| 33 | God Emperor unlocks all powers | PASS (unit test of unlockAll); transformation flow is CODE |
| 34 | Fusion validates compatibility | PASS (unit tests) |
| 35 | Universe History records real events | CODE (events recorded at real call sites); store tests |
| 36 | Character Collection persists | PASS (store round trip) |
| 37 | Reopening restores AI state | PASS (store round trip incl. memories and strategies); live reopen is CODE |
| 38 | Performance settings change workloads | PASS (options.txt / runtime.json unit tests); the effect on FPS was not measured |
| 39 | Ordinary multiplayer functional | NOT VERIFIED |
| 40 | GitHub Actions produces artifacts | PASS: run 50248046409 succeeded (both jobs); artifact `Minecraft-Marvel-AI-Windows-x64` (~80 MB) and `test-reports`. Not yet installed on a Windows PC |

## Not tested / not claimed
- No benchmarks on a GT 1030 or any Windows PC. No FPS numbers are claimed.
- No end-to-end run of the client (rendering, HUD, power wheel, autopilot) because there was no display GPU or Microsoft account. The client code compiles against 26.4.
- The official-launcher integration (profile + Store app launch) was unit-tested on file level only.

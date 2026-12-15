# Roadmap

## Delivered in V0.2.0 “One Block Earth”

From the V0.1.0 roadmap: a gameplay test server now exists. It is the **official** 26.4 server rather
than a loopback fixture, so block breaking, drops, crafting, farms, clothing, coins and persistence are
tested in CI (`server/test/oneblock.real.test.mjs`). Device validation, a live Microsoft-account
certification run and a replay player are still open (below).

## V0.3.0 targets (development targets, not features)

1. **Device validation.** iPhone 16 Pro benchmarks with 1, 3 and 5 AI players (tokens/s, RSS, thermal
   state, POV fps per profile) published in PERFORMANCE.md, then tuned defaults.
2. **Live certification.** One real 26.4 server, five signed-in Microsoft accounts, a recorded One Block
   session: phases, a farm, a coin trade and an Earth patch, recorded as a live-verification entry.
3. **Autonomous seasons.** Long runs in which the AI players reach the Woodland and Agriculture phases on
   their own (no console fixtures), with the chronicle as the record.
4. **Engineering survival.** Survival construction helpers that are themselves built in game (scaffolds,
   tunnel bores, flying machines), each verified on the server before the mode is enabled.
5. **Richer Earth blueprints.** Building footprints and roads from openly licensed map data, with
   attribution, as optional planned structures (never pre-placed).
6. **Content.** Reach the 500-garment target; more verified farm designs (stone generator, iron farm,
   villager trading hall); 26.4 upstream merge (move to released PrismarineJS packages).
7. **Rendering.** Clothing colours on player boxes, greedy meshing, simple lighting, optional user-supplied
   resource packs.
8. **Replay player** for `replays/*.jsonl` inside Recording Studio.

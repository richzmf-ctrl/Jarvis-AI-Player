# V0.2.0 upgrade roadmap

1. **Device validation.** Benchmark on iPhone 16 Pro (tokens/s, RSS, thermals with 1/3/5 players) and
   publish the results in PERFORMANCE.md. Tune defaults from the data.
2. **Live server certification.** A repeatable test against a real 26.4 Paper server with five real
   accounts, recorded as a ZMF live-verification entry (spawn, chunks, movement, chat, PvP, Lifesteal
   plugin heart changes).
3. **Upstream 26.4.** Move to released npm versions once PrismarineJS merges 26.4. Fix or upstream the
   remaining mineflayer internal-test failures. Add 26.2/26.3 if minecraft-data gains their protocols.
4. **Gameplay test server.** Extend the loopback fixture with block breaking, item drops, crafting
   windows and furnace windows so gather/craft/smelt/build skills are tested in CI.
5. **Rendering.** Optional user-supplied resource packs (textures loaded from a pack the user provides),
   greedy meshing, block models for slabs/stairs/fences, and simple smooth lighting from the light data
   the server sends.
6. **Replay player.** Play back `replays/*.jsonl` (camera + chat + journal) inside Recording Studio.
   Add highlight scoring and automatic chapter titles.
7. **AI.** Per-player LoRA personalities, longer-term memory summaries, alliance diplomacy prompts and
   negotiated trades with item-level verification.
8. **Background-friendly sessions.** Smarter resume: rejoin only players whose schedule is active, and
   give a summary of what happened while the app was closed (from the server journal only).
9. **Accounts.** Guided Azure app registration, and Keychain access-group sharing for an optional
   companion app.

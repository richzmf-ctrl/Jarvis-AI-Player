# Known limitations (V0.1.0)

- **Java 1.21.4 only** (protocol 769) for AI players. Other versions show in status but AI can't join. Use ViaVersion on the server to bridge versions.
- **Offline-mode servers only.** No Microsoft auth yet, so AI players need `online-mode=false` on a server you administer (whitelist it). JARVIS never bypasses authentication — online-mode servers are refused with an explanation.
- **No LLM yet.** Dialogue is rule-based and personality-conditioned, built from real events and memories. Model files can already be managed.
- **Gameplay depth:** AI players walk, path-find, mine by hand, fight/flee mobs, follow, explore, greet, chat, respawn. They do not craft, build, farm, trade, manage inventory, or eat yet.
- **Physics are simplified**; servers may occasionally correct positions (“moved wrongly”) – JARVIS accepts the server correction.
- **Videos** are top-down reconstructions of recorded data, silent, not first-person 3D.
- **Foreground only.** iOS suspends networking for background apps; JARVIS disconnects AI players cleanly and can reconnect when reopened. Playing in the official Minecraft app on the same iPhone suspends JARVIS — use a second device to play alongside your AI players.
- **20 simultaneous players is a target, not a verified result.** Run More › System Performance › Stress test on your iPhone; it reports measured results and stops at the first failure.
- No 3D client, no Bedrock gameplay, no Simple Voice Chat audio, no phone-hosted server.

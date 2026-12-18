# Licenses

| Component | License | Notes |
|---|---|---|
| Launcher (`launcher-ios/`) | GPL-3.0 | Fork of Zenith Launcher v1.0.3 (PojavLauncher / Amethyst lineage). Full text: `LICENSE`, `launcher-ios/LICENSE`. Upstream third-party notices remain in `launcher-ios/`. |
| ZMF engines, LivingPlayer AI mod, presets, blueprints, workflow | GPL-3.0-only | Distributed with the launcher under the same terms. Copyright ZMF Technologies. |
| Fabric loader, Fabric API, Fabric Loom | Apache-2.0 | Not bundled in the IPA; Fabric API is downloaded by the user. |
| Java runtimes bundled by the upstream build | GPL-2.0 with Classpath Exception | As in upstream. |
| ZMF Marvel Runtime V0.1.2 (powers, AI SMP, presets) | GPL-3.0-only | Copyright ZMF Technologies. Hero, power and universe presets are original JSON data. |
| ZMF Multiverse V0.1.2 (addon mod) | GPL-3.0-only | Copyright ZMF Technologies. Universes, casts and custom planets are original data. |
| Elevation data (Earth-Prime) | Mapzen/AWS Terrarium tiles | Downloaded on the user's device and cached there; not redistributed. Sources include SRTM, GMTED, ETOPO1 and others (see the AWS Terrain Tiles attribution). |
| Map data (Earth-Prime) | © OpenStreetMap contributors, ODbL 1.0 | Fetched through the public Overpass API on the user's device; not redistributed. |
| Speech | Apple AVSpeechSynthesizer | System framework on the device; no voices or audio are bundled. |
| Download mirror | BMCLAPI (bangbang93) | Used only as a fallback when Mojang's servers fail; each file is checked against Mojang's official SHA-1 before it is kept. Nothing from it is redistributed. |

**Minecraft is not included.** No Mojang/Microsoft game files are bundled in any artifact.
The game is downloaded by the launcher after Microsoft sign-in with an account that owns
Minecraft: Java Edition. CI downloads the official client jar only to compile and test the mod
and does not publish it. Minecraft is a trademark of Mojang/Microsoft; Marvel and the Avengers
names are trademarks of Marvel; this project is not affiliated with or endorsed by either.
No Baritone or other third-party automation code is used.
AI players use Minecraft's own built-in default skins, which are loaded from the user's game files and not shipped. Characters inspired by real people are fictional AI simulations.

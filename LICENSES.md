# Licenses

| Component | License | Notes |
|---|---|---|
| Launcher (`launcher-ios/`) | GPL-3.0 | Fork of Zenith Launcher v1.0.3 (PojavLauncher / Amethyst lineage). Full text: `LICENSE`, `launcher-ios/LICENSE`. Upstream third-party notices remain in `launcher-ios/`. |
| ZMF engines, LivingPlayer AI mod, presets, blueprints, workflow | GPL-3.0-only | Distributed with the launcher under the same terms. Copyright ZMF Technologies. |
| Fabric loader, Fabric API, Fabric Loom | Apache-2.0 | Not bundled in the IPA; Fabric API is downloaded by the user. |
| Java runtimes bundled by the upstream build | GPL-2.0 with Classpath Exception | As in upstream. |

**Minecraft is not included.** No Mojang/Microsoft game files are bundled in any artifact.
The game is downloaded by the launcher after Microsoft sign-in with an account that owns
Minecraft: Java Edition. CI downloads the official client jar only to compile and test the mod
and does not publish it. Minecraft is a trademark of Mojang/Microsoft; Marvel and the Avengers
names are trademarks of Marvel; this project is not affiliated with or endorsed by either.
No Baritone or other third-party automation code is used.

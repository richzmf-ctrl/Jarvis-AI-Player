# In-game acceptance run

Both files in this folder are copied from real runs of the mod inside Minecraft Java Edition
26.4.1 (Fabric loader 0.20.1, Fabric API 0.169.5+26.4.1). They are the input for TEST-REPORT.md
(`tests/v011_report.py`).

* `results.json`: the V0.1.0 LivingPlayer suite (T01-T11), `:minecraft-ai-mod:runAutotest`.
* `results-v011.json`: the V0.1.1 suite (V01-V17), `:minecraft-ai-mod:runAutotest011`.
  It covers the AI SMP, Character Creator, presets, RealitySKIN, Sacrifice Chamber, XP Reactor,
  unlocks, God Emperor Mode, all 30 powers one by one (`marvel/dev/PowerTester.java`), Water
  Walking, performance presets, Universe History, Collection, world close/reopen and SMP dismissal.
  The harness is `minecraft-ai-mod/src/main/java/com/zmf/ai/marvel/dev/MarvelAutoTest.java`.

How it was produced (Linux, no GPU):

```sh
export SDL_VIDEO_FORCE_EGL=1 SDL_VIDEO_X11_FORCE_EGL=1
xvfb-run -a -s "-screen 0 1280x720x24 +extension GLX +render -noreset" \
  ./gradlew :minecraft-ai-mod:runAutotest      # or :runAutotest011
```

`runAutotest` starts the real game client with `-Dzmf.autotest=true`. The harness
(`minecraft-ai-mod/src/main/java/com/zmf/ai/mod/dev/AutoTest.java`):

1. creates a new survival world (seed 4242, Easy) through the game's own world-creation flow;
2. runs T01-T11: prompts go through PromptDNA exactly as typed text would, and the AI
   plays only through key mappings and camera rotation. Manual-input tests (T05, T06) send
   real X11 key events with `xdotool`;
3. writes `run-autotest/zmf-autotest/results.json` and screenshots.

The world, mob spawns and terrain are the real game, so runs differ: a run can fail
because of what happens in the world (e.g. the player dies). Each result records the
activity feed so failures can be read. Nothing is simulated.

This is **not** a device test. Rendering is Mesa llvmpipe (software) under Xvfb on Linux.
Installation and play on an iPhone or iPad were not performed.

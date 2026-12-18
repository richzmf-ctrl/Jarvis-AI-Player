package com.zmf.ai.mod.dev;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.zmf.ai.livingplayer.ControlMode;
import com.zmf.ai.mod.Agent;
import com.zmf.ai.mod.LivingPlayerMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Developer acceptance harness. Inert unless the game is started with -Dzmf.autotest=true.
 * Creates a fresh survival world, gives the AI real prompts through PromptDNA, lets it play
 * through ordinary inputs and records what actually happened (no results are simulated).
 */
public final class AutoTest {
    private final Minecraft mc;
    private final List<Step> steps = new ArrayList<>();
    private final JsonArray results = new JsonArray();
    private int index = -1;
    private int stepTicks;
    private int worldTicks;
    private boolean worldRequested;
    private final long seed = Long.getLong("zmf.autotest.seed", 4242L);

    interface Check { Boolean poll(AutoTest t, int ticks); }
    record Step(String id, String name, int timeoutTicks, Runnable start, Check check) {}

    public AutoTest(Minecraft mc) {
        this.mc = mc;
        var rt = (java.util.function.Supplier<com.zmf.ai.mod.ZmfRuntime>) LivingPlayerMod::runtime;
        steps.add(new Step("T01", "Live registry analysed by ItemDNA", 40, () -> {}, (t, k) ->
                rt.get().kb() != null && rt.get().kb().size() > 1000 && rt.get().kb().recipeCount() > 1000 ? Boolean.TRUE : null));
        steps.add(new Step("T02", "Bundled hero presets and blueprints load", 20, () -> {}, (t, k) ->
                rt.get().heroes().all().size() >= 6 && rt.get().blueprints().all().size() >= 8 ? Boolean.TRUE : null));
        steps.add(new Step("T03", "Prompt 'get me a wooden pickaxe' -> AI obtains it in survival", 20 * 60 * 6, () -> {
            rt.get().setMode(ControlMode.SHARED);
            note("prompt", rt.get().submitPrompt("get me a wooden pickaxe"));
        }, (t, k) -> count("minecraft:wooden_pickaxe") > 0 ? Boolean.TRUE : null));
        steps.add(new Step("T04", "Prompt 'get me a stone pickaxe' -> AI mines stone and crafts it", 20 * 60 * 8, () ->
                note("prompt", rt.get().submitPrompt("get me a stone pickaxe")),
                (t, k) -> count("minecraft:stone_pickaxe") > 0 ? Boolean.TRUE : null));
        // Shelter test runs in daylight, right after the first tools (as a player would build before night).
        steps.add(new Step("T09", "AI establishes basic shelter (starter base blueprint: gathers materials, places blocks)", 20 * 60 * 15, () -> {
            rt.get().setMode(ControlMode.SHARED);
            note("prompt", rt.get().submitPrompt("build a starter base"));
        }, (t, k) -> {
            var mem = rt.get().memory();
            if (mem == null) return null;
            for (var st : mem.structures) {
                if (k % 400 == 0) note("progress", st.blueprint + " placements " + st.placementsDone + ", stages " + st.stagesCompleted + "/" + st.totalStages);
                if (st.blueprint.equals("starter_base") && st.stagesCompleted >= st.totalStages && st.totalStages > 0) return Boolean.TRUE;
            }
            if (rt.get().activeMission() == null && k > 200) return Boolean.FALSE;
            return null;
        }));
        steps.add(new Step("T05", "Manual gameplay works with the mod installed (real keyboard input, AI in manual mode)", 20 * 20, () -> {
            rt.get().setMode(ControlMode.MANUAL);
            startPos = mc.player.position();
            maxMoved = 0; keySeen = 0; physSeen = 0;
        }, (t, k) -> {
            if (k == 2) xdo("keydown", "w");
            if (k == 10) note("state", "screen=" + (mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getSimpleName())
                    + " paused=" + mc.isPaused() + " windowActive=" + mc.isWindowActive() + " mode=" + rt.get().mode());
            // W, then S, A, D for 1 s each (the player may be facing a wall after mining).
            String[] keys = {"w", "s", "a", "d"};
            int phase = k / 20;
            maxMoved = Math.max(maxMoved, mc.player.position().distanceTo(startPos));
            var o = mc.options;
            if (k % 20 == 10 && (com.zmf.ai.mod.Input.physicallyHeld(o.keyUp) || com.zmf.ai.mod.Input.physicallyHeld(o.keyDown)
                    || com.zmf.ai.mod.Input.physicallyHeld(o.keyLeft) || com.zmf.ai.mod.Input.physicallyHeld(o.keyRight))) physSeen++;
            if (k % 20 == 10 && (o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown())) keySeen++;
            if (k % 20 == 0 && k > 0) {
                xdo("keyup", keys[phase - 1]);
                if (phase < 4) xdo("keydown", keys[phase]);
            }
            if (k < 80) return null;
            note("moved", String.format("max %.2f blocks from start; key mappings down in %d/4 phases; physical key down in %d/4", maxMoved, keySeen, physSeen));
            note("aiDriving", String.valueOf(LivingPlayerMod.agent().input.active()));
            return maxMoved > 1.0 && keySeen == 4 && !LivingPlayerMod.agent().input.active();
        }));
        steps.add(new Step("T06", "AI assumes control, user takeover pauses it instantly, it resumes, emergency stop releases control", 20 * 60, () -> {
            rt.get().setMode(ControlMode.SHARED);
            note("prompt", rt.get().submitPrompt("get me 16 cobblestone"));
        }, (t, k) -> {
            var brain = LivingPlayerMod.brain();
            var input = LivingPlayerMod.agent().input;
            // Start 7 s in: T05's real key presses end right before this step, and the AI
            // correctly treats a still-held key as a takeover and waits 5 s before resuming.
            final int o0 = 140;
            if (k >= o0 + 20 && k < o0 + 100 && input.active()) drivingTicks++;
            if (k == o0 + 100) {
                aiWasDriving = drivingTicks >= 40;
                note("aiDriving", aiWasDriving + " (AI held the controls on " + drivingTicks + "/80 ticks; now: " + brain.status() + ")");
                xdo("keydown", "d");
            }
            if (k == o0 + 104) { pausedOnInput = brain.pausedByUser(); note("pausedWithin4Ticks", String.valueOf(pausedOnInput) + " / status=" + brain.status()); xdo("keyup", "d"); }
            if (k == o0 + 240) { resumed = !brain.pausedByUser(); note("resumedAfterIdle", String.valueOf(resumed) + " / status=" + brain.status()); }
            if (k < o0 + 245) return null;
            brain.emergencyStop("autotest");
            var o = mc.options;
            boolean anyDown = o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown() || o.keyJump.isDown()
                    || o.keyAttack.isDown() || o.keyUse.isDown() || o.keySprint.isDown() || o.keyShift.isDown();
            note("afterStop", "mode=" + rt.get().mode() + " anyKeyDown=" + anyDown + " activeMission=" + (rt.get().activeMission() != null));
            return aiWasDriving && pausedOnInput && resumed && !anyDown && rt.get().mode() == ControlMode.MANUAL;
        }));
        steps.add(new Step("T07", "AI locates food (hunts animals / harvests crops)", 20 * 60 * 6, () -> {
            rt.get().setMode(ControlMode.SHARED);
            foodStart = LivingPlayerMod.agent().snapshot().foodItems;
            var m = new com.zmf.ai.livingplayer.Mission("Find food");
            m.objectives.add(new com.zmf.ai.livingplayer.Objective(com.zmf.ai.livingplayer.Objective.Type.GATHER_SUPPLIES, "Collect food").arg("food", foodStart + 2));
            rt.get().startMission(m);
        }, (t, k) -> LivingPlayerMod.agent().snapshot().foodItems >= foodStart + 2 ? Boolean.TRUE : null));
        steps.add(new Step("T08", "Hero presets produce different equipment plans; prompts become missions", 60, () -> {
            note("ironman", rt.get().submitPrompt("become Iron Man"));
        }, (t, k) -> {
            var m = rt.get().activeMission();
            var iron = rt.get().loadout(rt.get().heroes().get("iron_man"));
            var thor = rt.get().loadout(rt.get().heroes().get("thor"));
            var hawk = rt.get().loadout(rt.get().heroes().get("hawkeye"));
            note("ironmanLoadout", iron.slots.toString());
            note("thorLoadout", thor.slots.toString());
            note("hawkeyeLoadout", hawk.slots.toString());
            boolean differ = !iron.slots.toString().equals(thor.slots.toString()) && !thor.slots.toString().equals(hawk.slots.toString());
            boolean ok = m != null && m.objectives.size() >= 4 && "iron_man".equals(rt.get().activeHero()) && differ;
            rt.get().cancelMission();
            return ok;
        }));
        steps.add(new Step("T10", "Performance modes change the AI's real work budget", 120, () -> {
            rt.get().setPerformance(com.zmf.ai.livingplayer.PerformanceSettings.Mode.EFFICIENCY);
        }, (t, k) -> {
            if (k < 20) return null;
            int eff = rt.get().effectiveSettings().planningIntervalTicks;
            rt.get().setPerformance(com.zmf.ai.livingplayer.PerformanceSettings.Mode.ADVANCED);
            int adv = rt.get().effectiveSettings().planningIntervalTicks;
            rt.get().setPerformance(com.zmf.ai.livingplayer.PerformanceSettings.Mode.ADAPTIVE);
            rt.get().governorTick();
            int adaptive = rt.get().effectiveSettings().planningIntervalTicks;
            note("planningInterval", "efficiency=" + eff + " advanced=" + adv + " adaptive@" + mc.getFps() + "fps=" + adaptive);
            rt.get().setPerformance(com.zmf.ai.livingplayer.PerformanceSettings.Mode.BALANCED);
            return eff == 100 && adv == 20 && adaptive >= 40;
        }));
        steps.add(new Step("T11", "Memory saved to disk for this world", 40, () -> rt.get().saveMemory(), (t, k) -> {
            try (var s = Files.list(rt.get().root().resolve("memory"))) { return s.anyMatch(p -> p.toString().endsWith(".json")) ? Boolean.TRUE : null; }
            catch (Exception e) { return Boolean.FALSE; }
        }));
    }

    private net.minecraft.world.phys.Vec3 startPos;
    private double maxMoved;
    private int keySeen, physSeen, drivingTicks;
    private boolean aiWasDriving, pausedOnInput, resumed;
    private int foodStart;

    /** Real X11 keyboard input into the game window (the same path a physical keyboard uses). */
    private static void xdo(String action, String key) {
        try {
            new ProcessBuilder("sh", "-c", "xdotool search --name Minecraft windowfocus 2>/dev/null; xdotool " + action + " " + key)
                    .inheritIO().start().waitFor(2, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) { System.out.println("[ZMF-AUTOTEST] xdotool failed: " + e); }
    }

    private int count(String id) {
        var a = LivingPlayerMod.agent();
        return a == null || mc.player == null ? 0 : a.count(id);
    }

    private JsonObject current;
    private void note(String k, String v) {
        System.out.println("[ZMF-AUTOTEST] " + k + ": " + v);
        if (current != null) current.addProperty(k, v);
    }

    public void tick() {
        if (index >= steps.size()) return;
        if (mc.player == null || mc.level == null) {
            if (!worldRequested && (mc.gui.screen() instanceof TitleScreen || mc.gui.screen() != null && mc.gui.screen().getClass().getSimpleName().contains("Onboarding"))) {
                worldRequested = true;
                System.out.println("[ZMF-AUTOTEST] creating world, seed " + seed);
                LevelSettings settings = new LevelSettings("zmf-autotest", GameType.SURVIVAL, new LevelSettings.DifficultySettings(Difficulty.EASY, false, false),
                        true, WorldDataConfiguration.DEFAULT);
                mc.createWorldOpenFlows().createFreshLevel("zmf-autotest-" + System.currentTimeMillis(), settings,
                        new WorldOptions(seed, true, false), WorldPresets::createNormalWorldDimensions, mc.gui.screen());
            }
            return;
        }
        if (++worldTicks < 200) return; // let chunks load and the AI initialise
        if (index < 0 || stepDone) startNext();
        if (index >= steps.size()) return;
        Step s = steps.get(index);
        stepTicks++;
        Boolean r = null;
        try { r = s.check().poll(this, stepTicks); } catch (RuntimeException e) { note("error", e.toString()); r = Boolean.FALSE; }
        if (r == null && stepTicks >= s.timeoutTicks()) r = Boolean.FALSE;
        if (stepTicks % 400 == 0) System.out.println("[ZMF-AUTOTEST] " + s.id() + " running " + stepTicks / 20 + "s: " + LivingPlayerMod.brain().status());
        if (r != null) finish(s, r);
    }

    private boolean stepDone;

    private void startNext() {
        stepDone = false;
        index++;
        stepTicks = 0;
        if (index >= steps.size()) { complete(); return; }
        Step s = steps.get(index);
        current = new JsonObject();
        current.addProperty("id", s.id());
        current.addProperty("name", s.name());
        System.out.println("[ZMF-AUTOTEST] START " + s.id() + " " + s.name());
        s.start().run();
    }

    private void finish(Step s, boolean pass) {
        current.addProperty("result", pass ? "PASS" : "FAIL");
        current.addProperty("seconds", stepTicks / 20.0);
        current.addProperty("finalStatus", LivingPlayerMod.brain().status());
        if (mc.player != null) current.addProperty("inventory", LivingPlayerMod.agent().inventory().toString());
        JsonArray feed = new JsonArray();
        for (var e : LivingPlayerMod.runtime().feed().recent(25)) feed.add(e.category() + ": " + e.message());
        current.add("activity", feed);
        results.add(current);
        System.out.println("[ZMF-AUTOTEST] " + (pass ? "PASS " : "FAIL ") + s.id() + " " + s.name() + " (" + stepTicks / 20 + "s)");
        Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(), c -> {});
        if (!pass && LivingPlayerMod.brain() != null) LivingPlayerMod.brain().cancelTasks();
        if (LivingPlayerMod.runtime().activeMission() != null) LivingPlayerMod.runtime().cancelMission();
        write();
        stepDone = true;
    }

    private void write() {
        try {
            Path dir = mc.gameDirectory.toPath().resolve("zmf-autotest");
            Files.createDirectories(dir);
            JsonObject root = new JsonObject();
            root.addProperty("minecraft", net.minecraft.SharedConstants.getCurrentVersion().name());
            root.addProperty("seed", seed);
            root.addProperty("renderer", "Mesa llvmpipe (software) under Xvfb");
            root.add("results", results);
            Files.writeString(dir.resolve("results.json"), new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void complete() {
        write();
        System.out.println("[ZMF-AUTOTEST] COMPLETE");
        LivingPlayerMod.runtime().saveMemory();
        mc.stop();
    }
}

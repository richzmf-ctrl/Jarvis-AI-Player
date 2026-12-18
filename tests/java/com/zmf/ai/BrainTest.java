package com.zmf.ai;

import com.zmf.ai.itemdna.ItemCategory;
import com.zmf.ai.itemdna.ItemRecord;
import com.zmf.ai.livingplayer.AdaptiveGovernor;
import com.zmf.ai.livingplayer.BT;
import com.zmf.ai.livingplayer.Drive;
import com.zmf.ai.livingplayer.Mission;
import com.zmf.ai.livingplayer.Objective;
import com.zmf.ai.livingplayer.PerformanceSettings;
import com.zmf.ai.livingplayer.PlayerSnapshot;
import com.zmf.ai.livingplayer.UtilityReasoner;
import com.zmf.ai.memorydna.MemoryStore;
import com.zmf.ai.memorydna.WorldMemory;
import com.zmf.ai.moddna.ModCategory;
import com.zmf.ai.moddna.ModClassifier;
import com.zmf.ai.moddna.ModInfo;
import com.zmf.ai.moddna.ModSet;
import com.zmf.ai.survivaldna.HeroStage;
import com.zmf.ai.survivaldna.ProgressionEngine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BrainTest {
    @Test @DisplayName("Utility AI: badly hurt with distant hostiles eats to heal; flees only when they are close")
    void lowHealthEatsUnlessThreatIsClose() {
        PlayerSnapshot p = new PlayerSnapshot();
        p.health = 2; p.food = 15; p.foodItems = 3; p.hostilesNear = 2; p.nearestHostile = 16; p.nearestHostileType = "minecraft:creeper";
        assertEquals(Drive.EAT, new UtilityReasoner().decide(p, true).drive(), "a creeper 16 m away must not stop us from eating to regenerate");
        p.nearestHostile = 3;
        assertEquals(Drive.FLEE, new UtilityReasoner().decide(p, true).drive());
    }

    @Test @DisplayName("Utility AI: flee when weak and outnumbered, eat when hungry, shelter at night")
    void utility() {
        UtilityReasoner u = new UtilityReasoner();
        PlayerSnapshot p = new PlayerSnapshot();
        p.health = 4; p.hostilesNear = 3; p.nearestHostile = 4; p.nearestHostileType = "zombie"; p.foodItems = 5;
        assertEquals(Drive.FLEE, u.decide(p, true).drive());
        p = new PlayerSnapshot(); p.food = 5; p.foodItems = 3;
        assertEquals(Drive.EAT, new UtilityReasoner().decide(p, true).drive());
        p = new PlayerSnapshot(); p.night = true; p.foodItems = 5;
        assertEquals(Drive.SHELTER, new UtilityReasoner().decide(p, false).drive());
        p = new PlayerSnapshot(); p.foodItems = 5; p.health = 20; p.hostilesNear = 1; p.nearestHostile = 5; p.weaponDamage = 7; p.armorPoints = 15;
        assertEquals(Drive.FIGHT, new UtilityReasoner().decide(p, true).drive());
        p = new PlayerSnapshot(); p.inLava = true;
        assertEquals(Drive.ESCAPE_HAZARD, new UtilityReasoner().decide(p, true).drive());
    }

    @Test @DisplayName("Behaviour tree selector/sequence semantics")
    void behaviourTree() {
        BT.Blackboard bb = new BT.Blackboard();
        int[] ran = {0};
        BT.Node tree = BT.selector("root",
                BT.sequence("danger", BT.condition("hurt?", b -> b.get("hp", 20) < 6), BT.action("flee", b -> { ran[0] = 1; return BT.Status.RUNNING; })),
                BT.action("work", b -> { ran[0] = 2; return BT.Status.SUCCESS; }));
        assertEquals(BT.Status.SUCCESS, tree.tick(bb)); assertEquals(2, ran[0]);
        bb.put("hp", 3);
        assertEquals(BT.Status.RUNNING, tree.tick(bb)); assertEquals(1, ran[0]);
    }

    @Test @DisplayName("Acceptance 15 (core): memory survives an application restart")
    void memoryPersists(@TempDir Path dir) throws Exception {
        MemoryStore s1 = new MemoryStore(dir);
        WorldMemory m = s1.load("New World/save:1");
        m.activeHero = "iron_man";
        m.base = new WorldMemory.Location("minecraft:overworld", 10, 64, -20, 1);
        MemoryStore.remember(m, "minecraft:iron_ore", new WorldMemory.Location("minecraft:overworld", 1, 12, 3, 2));
        Mission mission = new Mission("Become Iron Man");
        mission.objectives.add(new Objective(Objective.Type.OBTAIN, "Obtain iron").arg("item", "minecraft:iron_ingot"));
        m.activeMission = mission;
        s1.save(m);
        // new process: new store instance reading the same directory
        MemoryStore s2 = new MemoryStore(dir);
        assertTrue(s2.exists("New World/save:1"));
        WorldMemory back = s2.load("New World/save:1");
        assertEquals("iron_man", back.activeHero);
        assertEquals(10, back.base.x());
        assertEquals(1, back.resources.get("minecraft:iron_ore").size());
        assertEquals("Become Iron Man", back.activeMission.title);
        assertEquals("minecraft:iron_ingot", back.activeMission.objectives.get(0).arg("item"));
        // separate per world
        assertNull(s2.load("Other World").activeHero);
    }

    @Test @DisplayName("Corrupt memory is quarantined, not fatal")
    void corruptMemory(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(MemoryStore.fileName("w")), "{not json");
        WorldMemory m = new MemoryStore(dir).load("w");
        assertEquals("w", m.worldId);
        try (var files = Files.list(dir)) { assertTrue(files.anyMatch(f -> f.getFileName().toString().contains("corrupt"))); }
    }

    @Test @DisplayName("Acceptance 17 (core): performance modes and adaptive governor")
    void performance() {
        PerformanceSettings eff = PerformanceSettings.preset(PerformanceSettings.Mode.EFFICIENCY);
        PerformanceSettings adv = PerformanceSettings.preset(PerformanceSettings.Mode.ADVANCED);
        assertTrue(eff.planningIntervalTicks > adv.planningIntervalTicks);
        assertTrue(eff.pathComplexity < adv.pathComplexity);
        PerformanceSettings user = PerformanceSettings.preset(PerformanceSettings.Mode.ADAPTIVE);
        AdaptiveGovernor g = new AdaptiveGovernor();
        PerformanceSettings hot = g.effective(user, new AdaptiveGovernor.Conditions(18, 0.08, 0.1, false, 3));
        PerformanceSettings cool = g.effective(user, new AdaptiveGovernor.Conditions(60, 0.6, 0.9, true, 0));
        assertEquals(1, hot.pathComplexity);
        assertEquals(3, cool.pathComplexity);
        assertFalse(cool.useLocalModel, "model only if the user allowed it");
    }

    @Test @DisplayName("Progression: fresh world starts at Origin; Evolution never runs out of objectives")
    void progression() {
        ProgressionEngine e = new ProgressionEngine();
        PlayerSnapshot fresh = new PlayerSnapshot();
        WorldMemory mem = new WorldMemory();
        assertEquals(HeroStage.ORIGIN, e.evaluate(fresh, mem, null));
        List<Objective> o = e.next(HeroStage.ORIGIN, fresh, mem, null, null);
        assertTrue(o.stream().anyMatch(x -> "minecraft:oak_log".equals(x.arg("item"))));
        assertTrue(o.stream().anyMatch(x -> x.type == Objective.Type.ESTABLISH_BASE));
        Set<Objective.Type> seen = new HashSet<>();
        for (int i = 0; i < 50; i++) { List<Objective> ev = e.next(HeroStage.EVOLUTION, fresh, mem, null, null); assertFalse(ev.isEmpty()); seen.add(ev.get(0).type); }
        assertTrue(seen.size() >= 3, "evolution should rotate through different objective kinds");
    }

    @Test @DisplayName("ModDNA classifies mods and detects mod-set changes")
    void modDna() {
        ModInfo m = new ModInfo("fiskheroes", "Fisk's Superheroes", "3.0", "Adds superhero suits and powers");
        ItemRecord r = new ItemRecord("fiskheroes:iron_man_mk50"); r.category = ItemCategory.ARMOR; r.abilities.put("flight", false);
        ItemRecord r2 = new ItemRecord("fiskheroes:mjolnir"); r2.abilities.put("lightning", false);
        Map<ModCategory, String> c = ModClassifier.classify(m, List.of(r, r2));
        assertTrue(c.containsKey(ModCategory.SUPERHERO), c.toString());
        ModInfo sodium = new ModInfo("sodium", "Sodium", "0.6", "Rendering optimization");
        assertTrue(ModClassifier.classify(sodium, List.of()).containsKey(ModCategory.PERFORMANCE));
        String f1 = ModSet.fingerprint(List.of(m, sodium));
        String f2 = ModSet.fingerprint(List.of(sodium, m));
        String f3 = ModSet.fingerprint(List.of(m));
        assertEquals(f1, f2);
        assertNotEquals(f1, f3);
    }
}

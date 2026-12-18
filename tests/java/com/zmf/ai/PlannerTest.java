package com.zmf.ai;

import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.itemdna.RecipeRecord;
import com.zmf.ai.itemdna.ToolTiers;
import com.zmf.ai.livingplayer.plan.ObtainPlanner;
import com.zmf.ai.livingplayer.plan.Plan;
import com.zmf.ai.livingplayer.plan.PlanStep;
import com.zmf.ai.livingplayer.plan.StepType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** HTN obtain-planner tests against the real Minecraft 26.4 recipe data. */
class PlannerTest {
    static ItemKnowledgeBase kb;

    @BeforeAll static void load() throws Exception {
        kb = VanillaData.kb();
        assumeTrue(kb != null, "Minecraft 26.4 client jar not available (set ZMF_MC_JAR)");
    }

    /**
     * Replays a plan against a simulated inventory and fails if any step's requirements
     * (ingredients, tool tier, station, fuel) are not met when it runs.
     */
    static Map<String, Integer> simulate(Plan plan, Map<String, Integer> start) {
        Map<String, Integer> inv = new HashMap<>(start);
        Set<String> stations = new HashSet<>();
        for (PlanStep s : plan.steps) {
            switch (s.type) {
                case GATHER -> {
                    if (s.rule.minTier > 0 || s.rule.tool.equals("shears")) {
                        boolean ok = inv.entrySet().stream().anyMatch(e -> e.getValue() > 0 && ToolTiers.kindOf(e.getKey()).equals(s.rule.tool)
                                && (s.rule.tool.equals("shears") || ToolTiers.tierOf(e.getKey()) >= s.rule.minTier));
                        assertTrue(ok, "missing tool for " + s.describe() + " inv=" + inv);
                    }
                    inv.merge(s.item, s.count, Integer::sum);
                }
                case PLACE_STATION -> { take(inv, s.item, 1, s); stations.add(s.item); }
                case CRAFT -> {
                    RecipeRecord r = kb.recipe(s.recipeId);
                    int times = Integer.parseInt(s.args.get("times"));
                    if (r.needsCraftingTable()) assertTrue(stations.contains(ObtainPlanner.CRAFTING_TABLE), "no crafting table for " + s.describe());
                    for (List<String> alts : r.ingredients) {
                        String have = alts.stream().filter(a -> inv.getOrDefault(a, 0) >= times).findFirst().orElse(null);
                        if (have == null) have = alts.stream().max((a, b) -> inv.getOrDefault(a, 0) - inv.getOrDefault(b, 0)).orElseThrow();
                        take(inv, have, times, s);
                    }
                    inv.merge(s.item, s.count, Integer::sum);
                }
                case SMELT -> {
                    assertTrue(stations.contains(ObtainPlanner.FURNACE), "no furnace for " + s.describe());
                    take(inv, s.args.get("input"), Integer.parseInt(s.args.get("times")), s);
                    take(inv, s.fuel, s.fuelCount, s);
                    inv.merge(s.item, s.count, Integer::sum);
                }
                case SMITH -> {
                    assertTrue(stations.contains(ObtainPlanner.SMITHING_TABLE));
                    RecipeRecord r = kb.recipe(s.recipeId);
                    for (List<String> alts : r.ingredients) {
                        String have = alts.stream().filter(a -> inv.getOrDefault(a, 0) >= 1).findFirst().orElse(null);
                        assertNotNull(have, "smithing ingredient missing " + alts);
                        take(inv, have, 1, s);
                    }
                    inv.merge(s.item, s.count, Integer::sum);
                }
                case EXPLORE -> inv.merge(s.item, s.count, Integer::sum);
                default -> fail("unexpected step " + s);
            }
        }
        return inv;
    }

    static void take(Map<String, Integer> inv, String id, int n, PlanStep s) {
        int have = inv.getOrDefault(id, 0);
        assertTrue(have >= n, "step '" + s.describe() + "' needs " + n + "x " + id + " but inventory has " + have);
        inv.put(id, have - n);
    }

    @Test @DisplayName("Acceptance 6/7: fresh world -> wooden pickaxe (collect wood, craft basic tools)")
    void woodenPickaxeFromNothing() {
        Plan p = new ObtainPlanner(kb).planObtain(Map.of(), Set.of(), "minecraft:wooden_pickaxe", 1);
        System.out.println(p);
        assertTrue(p.feasible);
        assertEquals(StepType.GATHER, p.steps.get(0).type);
        assertTrue(p.steps.get(0).item.endsWith("_log"));
        assertTrue(p.steps.stream().anyMatch(s -> s.type == StepType.PLACE_STATION && s.item.equals(ObtainPlanner.CRAFTING_TABLE)));
        Map<String, Integer> end = simulate(p, Map.of());
        assertTrue(end.get("minecraft:wooden_pickaxe") >= 1);
    }

    @Test @DisplayName("Fresh world -> iron pickaxe: wood, stone tools, furnace, iron ore, smelting")
    void ironPickaxeFromNothing() {
        Plan p = new ObtainPlanner(kb).planObtain(Map.of(), Set.of(), "minecraft:iron_pickaxe", 1);
        System.out.println(p);
        assertTrue(p.feasible);
        assertTrue(p.steps.stream().anyMatch(s -> s.type == StepType.GATHER && s.item.equals("minecraft:raw_iron")));
        assertTrue(p.steps.stream().anyMatch(s -> s.type == StepType.SMELT && s.item.equals("minecraft:iron_ingot")));
        assertTrue(p.steps.stream().anyMatch(s -> s.type == StepType.CRAFT && s.item.equals("minecraft:stone_pickaxe")),
                "iron ore needs a stone pickaxe first");
        Map<String, Integer> end = simulate(p, Map.of());
        assertTrue(end.get("minecraft:iron_pickaxe") >= 1);
    }

    @Test @DisplayName("Replacing a broken pickaxe while carrying cobblestone makes a stone one, not wood")
    void prefersStoneToolWhenCheap() {
        Map<String, Integer> inv = Map.of("minecraft:cobblestone", 20, "minecraft:stick", 4, "minecraft:spruce_planks", 4);
        Plan p = new ObtainPlanner(kb).planObtain(inv, Set.of(ObtainPlanner.CRAFTING_TABLE), "minecraft:cobblestone", 40);
        System.out.println(p);
        assertTrue(p.feasible, p.toString());
        assertTrue(p.steps.stream().anyMatch(s -> s.type == StepType.CRAFT && s.item.equals("minecraft:stone_pickaxe")), p.toString());
        assertTrue(p.steps.stream().noneMatch(s -> s.type == StepType.CRAFT && s.item.equals("minecraft:wooden_pickaxe")), p.toString());
    }

    @Test @DisplayName("Existing inventory is reused instead of re-gathering")
    void usesInventory() {
        Map<String, Integer> inv = Map.of("minecraft:iron_ingot", 3, "minecraft:stick", 2, "minecraft:crafting_table", 1);
        Plan p = new ObtainPlanner(kb).planObtain(inv, Set.of(), "minecraft:iron_pickaxe", 1);
        assertTrue(p.feasible);
        assertTrue(p.steps.stream().noneMatch(s -> s.type == StepType.GATHER), p.toString());
        simulate(p, inv);
    }

    @Test @DisplayName("Netherite chestplate: smithing with loot-only template is planned honestly")
    void netheriteNeedsSmithingAndExploration() {
        Plan p = new ObtainPlanner(kb).planObtain(Map.of("minecraft:diamond_chestplate", 1), Set.of(), "minecraft:netherite_chestplate", 1);
        System.out.println(p);
        assertTrue(p.feasible);
        assertTrue(p.steps.stream().anyMatch(s -> s.type == StepType.SMITH));
        assertTrue(p.steps.stream().anyMatch(s -> s.type == StepType.GATHER && s.item.equals("minecraft:ancient_debris")));
        assertTrue(p.steps.stream().anyMatch(s -> s.type == StepType.EXPLORE || s.type == StepType.CRAFT && s.item.contains("template")),
                "template must come from loot or duplication");
    }

    @Test @DisplayName("Shield, bow, torches, iron armor all plannable from scratch")
    void commonGear() {
        for (String id : List.of("minecraft:shield", "minecraft:bow", "minecraft:torch", "minecraft:iron_chestplate", "minecraft:furnace", "minecraft:crossbow")) {
            Plan p = new ObtainPlanner(kb).planObtain(Map.of(), Set.of(), id, 1);
            assertTrue(p.feasible, id + " -> " + p);
            assertTrue(simulate(p, Map.of()).getOrDefault(id, 0) >= 1, id);
        }
    }

    @Test @DisplayName("Unobtainable things are reported, not faked")
    void infeasible() {
        Plan p = new ObtainPlanner(kb).planObtain(Map.of(), Set.of(), "minecraft:bedrock", 1);
        assertFalse(p.feasible);
        assertFalse(p.missing.isEmpty());
    }
}

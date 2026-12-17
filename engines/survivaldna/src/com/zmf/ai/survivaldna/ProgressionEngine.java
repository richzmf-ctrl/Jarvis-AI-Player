package com.zmf.ai.survivaldna;

import com.zmf.ai.herodna.HeroPreset;
import com.zmf.ai.itemdna.ToolTiers;
import com.zmf.ai.livingplayer.Objective;
import com.zmf.ai.livingplayer.PlayerSnapshot;
import com.zmf.ai.memorydna.WorldMemory;
import com.zmf.ai.powerdna.HeroLoadout;
import com.zmf.ai.promptdna.MissionFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Autonomous superhero progression. Evaluates the current stage from real inventory/memory
 * state and generates the next objectives, so the AI keeps playing without prompts. Stage 7
 * (Evolution) never ends while the AI is active.
 */
public final class ProgressionEngine {
    private final Random random = new Random();

    public HeroStage evaluate(PlayerSnapshot p, WorldMemory mem, HeroLoadout loadout) {
        Map<String, Integer> inv = p.inventory;
        int pick = bestTier(inv, "pickaxe");
        boolean weapon = inv.keySet().stream().anyMatch(k -> k.endsWith("_sword") || k.endsWith("_axe"));
        boolean food = p.foodItems >= 4 || p.food >= 18;
        boolean shelter = mem.base != null || p.bedKnown;
        if (pick < 2 || !weapon || !food || !shelter) return HeroStage.ORIGIN;
        if (pick < 3 || p.armorPoints < 6) return HeroStage.TRAINING;
        double done = loadout == null ? 1 : loadout.completion(inv);
        if (done < 0.5) return HeroStage.IDENTITY;
        if (done < 0.95) return HeroStage.POWERS;
        WorldMemory.Structure hq = mem.structures.stream().filter(s -> "hq".equals(s.id)).findFirst().orElse(null);
        if (hq == null || hq.stagesCompleted < 1) return HeroStage.HEADQUARTERS;
        if (hq.stagesCompleted < hq.totalStages) return HeroStage.AVENGER;
        return HeroStage.EVOLUTION;
    }

    public List<Objective> next(HeroStage stage, PlayerSnapshot p, WorldMemory mem, HeroLoadout loadout, HeroPreset hero) {
        List<Objective> out = new ArrayList<>();
        Map<String, Integer> inv = p.inventory;
        switch (stage) {
            case ORIGIN -> {
                if (count(inv, "_log") < 8) out.add(MissionFactory.obtain("minecraft:oak_log", 12, false));
                if (bestTier(inv, "pickaxe") < 1) out.add(MissionFactory.obtain("minecraft:wooden_pickaxe", 1, false));
                if (bestTier(inv, "pickaxe") < 2) out.add(MissionFactory.obtain("minecraft:stone_pickaxe", 1, false));
                if (inv.keySet().stream().noneMatch(k -> k.endsWith("_sword"))) out.add(MissionFactory.obtain("minecraft:stone_sword", 1, true));
                if (p.foodItems < 4) out.add(new Objective(Objective.Type.GATHER_SUPPLIES, "Find food").arg("food", 8)
                        .spec("weapon", "8 food items", "hunt/harvest elsewhere", "eat and retreat"));
                if (mem.base == null) out.add(new Objective(Objective.Type.ESTABLISH_BASE, "Build a starter shelter").arg("blueprint", "starter_base")
                        .spec("flat site", "shelter built and base saved", "dig into a hillside instead", "continue at dawn"));
            }
            case TRAINING -> {
                if (bestTier(inv, "pickaxe") < 3) out.add(MissionFactory.obtain("minecraft:iron_pickaxe", 1, false));
                if (inv.getOrDefault("minecraft:iron_sword", 0) == 0 && inv.getOrDefault("minecraft:diamond_sword", 0) == 0) out.add(MissionFactory.obtain("minecraft:iron_sword", 1, true));
                for (String piece : new String[]{"chestplate", "leggings", "helmet", "boots"})
                    if (p.armorPoints < 15) out.add(MissionFactory.obtain("minecraft:iron_" + piece, 1, true));
                if (inv.getOrDefault("minecraft:shield", 0) == 0) out.add(MissionFactory.obtain("minecraft:shield", 1, true));
                out.add(MissionFactory.obtain("minecraft:torch", 16, false));
            }
            case IDENTITY, POWERS -> {
                if (loadout != null) for (String item : loadout.missing(inv)) out.add(MissionFactory.obtain(item, loadout.obtainGoals.get(item), true).arg("stage", stage.name().toLowerCase()));
                out.add(new Objective(Objective.Type.EQUIP_BEST, "Suit up").spec("loadout items", "best loadout equipped", "equip what exists", "re-evaluate"));
            }
            case HEADQUARTERS -> {
                String bp = hero != null && !hero.headquarters.blueprint.isEmpty() ? hero.headquarters.blueprint : "starter_base";
                out.add(new Objective(Objective.Type.ESTABLISH_BASE, "Build " + (hero != null ? hero.headquarters.name : "headquarters")).arg("blueprint", bp).arg("structure_id", "hq")
                        .spec("site matching the hero's preference", "first stage complete", "try another site", "gather materials and resume"));
            }
            case AVENGER -> {
                out.add(new Objective(Objective.Type.BUILD, "Continue headquarters construction").arg("structure_id", "hq")
                        .spec("materials", "next stage complete", "gather shortages", "resume"));
                out.add(new Objective(Objective.Type.GATHER_SUPPLIES, "Restock supplies").arg("food", 16)
                        .spec("weapon", "16 food", "hunt elsewhere", "eat"));
            }
            case EVOLUTION -> {
                // never stops: rotate between upgrades, exploration, expansion and maintenance
                int pickN = random.nextInt(4);
                switch (pickN) {
                    case 0 -> out.add(new Objective(Objective.Type.UPGRADE, "Look for superior equipment").arg("category", "all")
                            .spec("loadout", "a better item is obtained, or none exists", "keep current gear", "re-scan ItemDNA"));
                    case 1 -> out.add(new Objective(Objective.Type.EXPLORE, "Explore for new resources and abilities").arg("radius", 256)
                            .spec("food, armour", "new chunks recorded in memory", "turn back at radius", "return to base"));
                    case 2 -> out.add(new Objective(Objective.Type.BUILD, "Expand headquarters").arg("structure_id", "hq").arg("scale", 2)
                            .spec("materials", "expanded stage complete", "gather shortages", "resume"));
                    default -> out.add(new Objective(Objective.Type.GATHER_SUPPLIES, "Maintain supplies").arg("food", 24)
                            .spec("weapon", "24 food", "hunt elsewhere", "eat"));
                }
            }
        }
        return out;
    }

    static int bestTier(Map<String, Integer> inv, String kind) {
        int best = 0;
        for (var e : inv.entrySet()) if (e.getValue() > 0 && ToolTiers.kindOf(e.getKey()).equals(kind)) best = Math.max(best, ToolTiers.tierOf(e.getKey()));
        return best;
    }

    static int count(Map<String, Integer> inv, String suffix) {
        return inv.entrySet().stream().filter(e -> e.getKey().endsWith(suffix)).mapToInt(Map.Entry::getValue).sum();
    }
}

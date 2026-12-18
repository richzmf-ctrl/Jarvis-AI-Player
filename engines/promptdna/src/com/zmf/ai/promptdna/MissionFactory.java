package com.zmf.ai.promptdna;

import com.zmf.ai.architecturedna.BlueprintRegistry;
import com.zmf.ai.herodna.HeroPreset;
import com.zmf.ai.herodna.HeroRegistry;
import com.zmf.ai.itemdna.ItemCategory;
import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.itemdna.ItemRecord;
import com.zmf.ai.livingplayer.Mission;
import com.zmf.ai.livingplayer.Objective;
import com.zmf.ai.livingplayer.Objective.Type;
import com.zmf.ai.powerdna.CandidateScore;
import com.zmf.ai.powerdna.HeroLoadout;
import com.zmf.ai.powerdna.PowerMatcher;
import com.zmf.ai.powerdna.PowerWeights;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Turns validated intents into a Mission of executable objectives, each with requirements,
 * completion condition, failure handling and recovery behaviour.
 */
public final class MissionFactory {
    public record Context(ItemKnowledgeBase kb, HeroRegistry heroes, BlueprintRegistry blueprints,
                          Map<String, Integer> inventory, PowerWeights weights, String activeHeroId) {}

    private final Random random;

    public MissionFactory(long seed) { this.random = new Random(seed); }

    public Mission create(String prompt, List<Intent> intents, Context ctx) {
        Mission m = new Mission(title(prompt, intents));
        m.prompt = prompt;
        for (Intent i : intents) addObjectives(m, i, ctx);
        return m;
    }

    private String title(String prompt, List<Intent> intents) {
        String p = prompt.trim();
        return p.length() > 60 ? p.substring(0, 57) + "..." : p;
    }

    void addObjectives(Mission m, Intent i, Context ctx) {
        switch (i.type) {
            case BECOME_HERO -> becomeHero(m, ctx.heroes().get(i.arg("hero")), Boolean.parseBoolean(i.args.getOrDefault("gather_only", "false")), ctx);
            case BUILD -> {
                var bp = ctx.blueprints().get(i.arg("blueprint"));
                m.objectives.add(new Objective(Type.BUILD, "Build " + bp.name).arg("blueprint", bp.id).arg("scale", bp.minScale)
                        .spec("site found; materials gathered stage by stage", "every placement of every stage matches the blueprint",
                                "skip blocked placements, gather missing materials, re-check site", "resume from the last completed stage"));
            }
            case OBTAIN -> m.objectives.add(obtain(i.arg("item"), Integer.parseInt(i.args.getOrDefault("count", "1")), Boolean.parseBoolean(i.args.getOrDefault("equip", "false"))));
            case OBTAIN_BEST, UPGRADE -> {
                String cat = i.args.getOrDefault("category", "all");
                for (String item : bestUpgrades(ctx, cat)) m.objectives.add(obtain(item, 1, true));
                m.objectives.add(new Objective(Type.EQUIP_BEST, "Equip the best available gear")
                        .spec("items in inventory", "best armour/weapon equipped", "keep current gear", "re-evaluate equipment"));
                if (m.objectives.size() == 1) m.objectives.get(0).title += " (nothing better is obtainable right now)";
            }
            case ESTABLISH_BASE -> {
                String hq = ctx.activeHeroId() != null && ctx.heroes().get(ctx.activeHeroId()) != null
                        ? ctx.heroes().get(ctx.activeHeroId()).headquarters.blueprint : "";
                String bp = hq == null || hq.isEmpty() || ctx.blueprints().get(hq) == null ? "starter_base" : hq;
                Objective o = new Objective(Type.ESTABLISH_BASE, "Establish a base").arg("blueprint", bp);
                if (i.arg("structure") != null) o.arg("near", i.arg("structure"));
                o.spec("a safe, flat site", "base coordinates saved and first build stage complete", "try another site", "return to last known safe position");
                m.objectives.add(o);
            }
            case FIND_STRUCTURE -> m.objectives.add(new Objective(Type.FIND_STRUCTURE, "Find a " + i.arg("structure").replace('_', ' '))
                    .arg("structure", i.arg("structure"))
                    .spec("food and basic tools", "structure blocks observed and location saved to memory",
                            "spiral outward through unexplored chunks up to the exploration limit", "return toward base if health or food is low"));
            case GATHER_SUPPLIES -> {
                m.objectives.add(obtain("minecraft:oak_log", 32, false));
                m.objectives.add(obtain("minecraft:cobblestone", 64, false));
                m.objectives.add(obtain("minecraft:coal", 16, false));
                m.objectives.add(obtain("minecraft:torch", 32, false));
                m.objectives.add(new Objective(Type.GATHER_SUPPLIES, "Collect food").arg("food", 16)
                        .spec("weapon recommended", "at least 16 food items", "hunt other animals or harvest crops", "eat and retreat"));
            }
            case PREPARE_FOR -> prepare(m, i.arg("target"), ctx);
            case EXPLORE -> m.objectives.add(new Objective(Type.EXPLORE, "Explore the surroundings").arg("radius", 160)
                    .spec("food", "new chunks visited and resources recorded", "turn back at the radius", "return to base"));
            case SURPRISE -> surprise(m, ctx);
            case ASCEND -> {
                m.objectives.add(obtain("minecraft:stone_pickaxe", 1, true));
                m.objectives.add(new Objective(Type.ASCEND, "Autonomous Ascension: earn Power Cores and unlock a power").arg("powers", 1)
                        .spec("Marvel runtime on the server", "a new power unlocked with earned Power Cores", "gather more sacrificial material", "convert spare XP"));
            }
            case STOP -> m.objectives.add(new Objective(Type.STOP, "Stop and return control"));
            case RESUME, STATUS, SET_MODE, UNKNOWN -> {}
        }
    }

    public static Objective obtain(String item, int count, boolean equip) {
        Objective o = new Objective(Type.OBTAIN, "Obtain " + count + "x " + item.substring(item.indexOf(':') + 1).replace('_', ' '))
                .arg("item", item).arg("count", count);
        if (equip) o.arg("equip", true);
        return o.spec("tools/stations planned by the HTN planner", "inventory contains " + count + "x " + item,
                "re-plan from the current inventory; try alternative recipes or sources", "retreat, recover health, resume");
    }

    private void becomeHero(Mission m, HeroPreset hero, boolean gatherOnly, Context ctx) {
        m.heroId = hero.id;
        m.title = (gatherOnly ? "Gather everything to become " : "Become ") + hero.name;
        HeroLoadout lo = new PowerMatcher(ctx.kb()).match(hero, ctx.inventory(), ctx.weights());
        // Stage 1-2 (origin/training): basic survival kit first
        m.objectives.add(obtain("minecraft:stone_pickaxe", 1, false).arg("stage", "origin"));
        m.objectives.add(obtain("minecraft:stone_sword", 1, false).arg("stage", "origin"));
        m.objectives.add(new Objective(Type.GATHER_SUPPLIES, "Secure food").arg("food", 8).arg("stage", "origin")
                .spec("weapon", "8+ food items", "hunt or harvest elsewhere", "eat and retreat"));
        m.objectives.add(obtain("minecraft:iron_pickaxe", 1, false).arg("stage", "training"));
        // Stage 3-4 (identity/powers): the PowerDNA loadout, cheapest first
        List<Map.Entry<String, Integer>> goals = new ArrayList<>(lo.obtainGoals.entrySet());
        List<CandidateScore> all = new ArrayList<>(lo.slots.values());
        all.addAll(lo.support);
        goals.sort(Comparator.comparingDouble(e -> all.stream().filter(c -> c.item.equals(e.getKey())).mapToDouble(c -> c.planCost).min().orElse(0)));
        for (var g : goals) {
            boolean slotItem = lo.slots.values().stream().anyMatch(c -> c.item.equals(g.getKey()));
            Objective o = obtain(g.getKey(), g.getValue(), slotItem).arg("stage", slotItem ? "identity" : "powers");
            all.stream().filter(c -> c.item.equals(g.getKey()) && !c.enchantments.isEmpty()).findFirst()
                    .ifPresent(c -> o.arg("enchantments", String.join(",", c.enchantments)));
            m.objectives.add(o);
        }
        if (!gatherOnly) {
            m.objectives.add(new Objective(Type.EQUIP_BEST, "Suit up as " + hero.name).arg("hero", hero.id).arg("stage", "identity")
                    .spec("loadout items in inventory", "loadout equipped", "equip what is available", "re-evaluate"));
            String hq = hero.headquarters.blueprint;
            if (hq != null && ctx.blueprints().get(hq) != null) {
                m.objectives.add(new Objective(Type.ESTABLISH_BASE, "Build " + hero.headquarters.name).arg("blueprint", hq).arg("stage", "headquarters")
                        .spec("site matching '" + hero.headquarters.siteType + "'", "first stage of " + hq + " complete",
                                "try another site", "continue gathering materials"));
            }
            m.openEnded = true; // Stage 7: evolution continues while the AI is active
        }
        m.heroId = hero.id;
        for (String u : lo.unavailable) {
            Objective note = new Objective(Type.WAIT, "Unavailable: " + u);
            note.status = Objective.Status.BLOCKED;
            note.lastError = "No equivalent exists in this world; the AI will not pretend it does.";
            m.objectives.add(note);
        }
    }

    /** Next-tier items better than what the player has, for the category. */
    List<String> bestUpgrades(Context ctx, String cat) {
        List<String> out = new ArrayList<>();
        Map<String, Integer> inv = ctx.inventory();
        if (cat.equals("armor") || cat.equals("all")) {
            for (String slot : new String[]{"HEAD", "CHEST", "LEGS", "FEET"}) {
                double cur = inv.keySet().stream().map(ctx.kb()::item).filter(r -> r != null && r.category == ItemCategory.ARMOR && r.equipSlot.name().equals(slot)).mapToDouble(r -> r.defense).max().orElse(0);
                bestObtainable(ctx, r -> r.category == ItemCategory.ARMOR && r.equipSlot.name().equals(slot) && r.defense > cur + 0.01, r -> r.defense).ifPresent(out::add);
            }
        }
        if (cat.equals("weapon") || cat.equals("all")) {
            double cur = inv.keySet().stream().map(ctx.kb()::item).filter(r -> r != null && r.category == ItemCategory.WEAPON).mapToDouble(r -> r.combat).max().orElse(0);
            bestObtainable(ctx, r -> r.category == ItemCategory.WEAPON && r.combat > cur + 0.01, r -> r.combat).ifPresent(out::add);
        }
        if (cat.equals("tools") || cat.equals("all")) {
            int cur = inv.keySet().stream().filter(k -> k.endsWith("_pickaxe")).mapToInt(com.zmf.ai.itemdna.ToolTiers::tierOf).max().orElse(0);
            for (String t : new String[]{"minecraft:stone_pickaxe", "minecraft:iron_pickaxe", "minecraft:diamond_pickaxe"})
                if (com.zmf.ai.itemdna.ToolTiers.tierOf(t) > cur) { out.add(t); break; }
        }
        if (cat.equals("ranged")) bestObtainable(ctx, r -> r.category == ItemCategory.RANGED_WEAPON, r -> r.combat).ifPresent(out::add);
        return out;
    }

    private java.util.Optional<String> bestObtainable(Context ctx, java.util.function.Predicate<ItemRecord> filter, java.util.function.ToDoubleFunction<ItemRecord> value) {
        var planner = new com.zmf.ai.livingplayer.plan.ObtainPlanner(ctx.kb());
        return ctx.kb().items().stream().filter(filter).sorted(Comparator.comparingDouble(value).reversed()).limit(6)
                .filter(r -> planner.planObtain(ctx.inventory(), java.util.Set.of(), r.id, 1).feasible)
                .map(r -> r.id).findFirst();
    }

    private void prepare(Mission m, String target, Context ctx) {
        switch (target) {
            case "ender_dragon", "end" -> {
                m.title = "Prepare for the Ender Dragon";
                for (String s : bestUpgrades(ctx, "armor")) m.objectives.add(obtain(s, 1, true));
                m.objectives.add(obtain("minecraft:bow", 1, false));
                m.objectives.add(obtain("minecraft:arrow", 64, false));
                m.objectives.add(obtain("minecraft:cobblestone", 64, false));
                m.objectives.add(obtain("minecraft:ender_pearl", 12, false));
                m.objectives.add(obtain("minecraft:blaze_rod", 6, false));
                m.objectives.add(obtain("minecraft:ender_eye", 12, false));
                m.objectives.add(new Objective(Type.GATHER_SUPPLIES, "Collect food").arg("food", 32)
                        .spec("weapon", "32 food items", "hunt elsewhere", "eat and retreat"));
                Objective travel = new Objective(Type.WAIT, "Locate the stronghold and enter the End");
                travel.status = Objective.Status.BLOCKED;
                travel.lastError = "Stronghold triangulation and End travel are not automated in V0.1.0; the AI stops once prepared.";
                m.objectives.add(travel);
            }
            case "nether" -> {
                m.objectives.add(obtain("minecraft:iron_pickaxe", 1, false));
                m.objectives.add(obtain("minecraft:flint_and_steel", 1, false));
                m.objectives.add(obtain("minecraft:golden_helmet", 1, true));
                for (String s : bestUpgrades(ctx, "armor")) m.objectives.add(obtain(s, 1, true));
                m.objectives.add(obtain("minecraft:cobblestone", 64, false));
            }
            case "night" -> {
                m.objectives.add(obtain("minecraft:torch", 16, false));
                m.objectives.add(new Objective(Type.SURVIVE_NIGHT, "Secure shelter for the night")
                        .spec("blocks", "inside an enclosed space or asleep", "dig into a hillside", "fight defensively"));
            }
            default -> {
                for (String s : bestUpgrades(ctx, "all")) m.objectives.add(obtain(s, 1, true));
                m.objectives.add(new Objective(Type.GATHER_SUPPLIES, "Collect food").arg("food", 16)
                        .spec("weapon", "16 food items", "hunt elsewhere", "eat"));
            }
        }
    }

    private void surprise(Mission m, Context ctx) {
        HeroPreset h = ctx.activeHeroId() != null ? ctx.heroes().get(ctx.activeHeroId()) : null;
        if (h == null) {
            List<HeroPreset> all = new ArrayList<>(ctx.heroes().all());
            h = all.get(random.nextInt(all.size()));
        }
        HeroLoadout lo = new PowerMatcher(ctx.kb()).match(h, ctx.inventory(), ctx.weights());
        List<String> missing = lo.missing(ctx.inventory());
        if (missing.isEmpty()) {
            m.title = "Surprise: " + h.name + " headquarters upgrade";
            m.objectives.add(new Objective(Type.ESTABLISH_BASE, "Expand " + h.headquarters.name).arg("blueprint", h.headquarters.blueprint).arg("scale", 2));
        } else {
            String pick = missing.get(random.nextInt(missing.size()));
            m.title = "Surprise: new " + h.name + " gear";
            m.objectives.add(obtain(pick, lo.obtainGoals.getOrDefault(pick, 1), true));
        }
    }
}

package com.zmf.ai.mod;

import com.zmf.ai.architecturedna.Blueprint;
import com.zmf.ai.herodna.HeroPreset;
import com.zmf.ai.itemdna.EquipSlot;
import com.zmf.ai.itemdna.ItemRecord;
import com.zmf.ai.livingplayer.Objective;
import com.zmf.ai.memorydna.MemoryStore;
import com.zmf.ai.memorydna.WorldMemory;
import com.zmf.ai.mod.task.*;
import com.zmf.ai.powerdna.HeroLoadout;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Translates validated mission objectives into executable gameplay tasks. */
public final class ObjectiveTasks {
    private ObjectiveTasks() {}

    public static Task forObjective(Agent a, Objective o) {
        ZmfRuntime rt = a.rt;
        switch (o.type) {
            case OBTAIN -> {
                String item = o.arg("item");
                int count = Integer.parseInt(o.args.getOrDefault("count", "1"));
                List<Task> seq = new ArrayList<>();
                seq.add(new ObtainTask(item, count));
                if (Boolean.parseBoolean(o.args.getOrDefault("equip", "false"))) seq.add(new EquipTask(slotFor(rt, item)));
                if (o.arg("enchantments") != null)
                    rt.feed().log("plan", "Enchantments " + o.arg("enchantments") + " for " + item + " are recommended; enchanting is not automated in V0.1.0");
                return new Sequence(o.title, seq);
            }
            case EQUIP_BEST -> {
                HeroPreset hero = rt.heroes().get(o.args.getOrDefault("hero", rt.activeHero()));
                Map<String, String> wanted = new LinkedHashMap<>();
                if (hero != null) {
                    HeroLoadout l = rt.loadout(hero);
                    if (l != null) l.slots.forEach((slot, c) -> { if (a.count(c.item) > 0) wanted.put(slot, c.item); });
                }
                return new EquipTask(wanted);
            }
            case BECOME_HERO -> {
                if (o.arg("hero") != null) rt.setActiveHero(o.arg("hero"));
                return new MiscTasks.Wait(1, o.title);
            }
            case BUILD, ESTABLISH_BASE -> {
                String bpId = o.arg("blueprint");
                String structureId = o.args.getOrDefault("structure_id", o.type == Objective.Type.ESTABLISH_BASE ? (bpId == null || bpId.equals("starter_base") ? "base" : "hq") : "build-" + bpId);
                if (bpId == null && "hq".equals(structureId)) {
                    HeroPreset hero = rt.heroes().get(rt.activeHero());
                    bpId = hero != null ? hero.headquarters.blueprint : "starter_base";
                }
                Blueprint bp = rt.blueprints().get(bpId);
                if (bp == null) return new FailTask(o.title, "unknown blueprint " + bpId);
                int scale = Integer.parseInt(o.args.getOrDefault("scale", String.valueOf(bp.minScale)));
                return new BuildTask(bp, scale, structureId, o.type == Objective.Type.ESTABLISH_BASE);
            }
            case EXPLORE -> { return new ExploreTask(Integer.parseInt(o.args.getOrDefault("radius", "160"))); }
            case FIND_STRUCTURE -> {
                String s = o.args.getOrDefault("structure", "village");
                Set<String> sig = STRUCTURE_SIGNATURES.get(s);
                if (sig == null) return new FailTask(o.title, "no observable block signature is known for " + s);
                Predicate<BlockState> p = st -> sig.contains(Agent.id(st));
                ExploreTask ex = new ExploreTask(Integer.parseInt(o.args.getOrDefault("radius", "512")), p);
                return new Sequence(o.title, List.of(ex)) {
                    @Override protected Status run(Agent ag) {
                        Status st = super.run(ag);
                        if (st == Status.SUCCESS && ex.found != null && ag.rt.memory() != null) {
                            MemoryStore.remember(ag.rt.memory(), "structure:" + s, new WorldMemory.Location(ag.level().dimension().identifier().toString(),
                                    ex.found.getX(), ex.found.getY(), ex.found.getZ(), System.currentTimeMillis()));
                            ag.rt.feed().log("explore", "Found " + s.replace('_', ' ') + " at " + ex.found.toShortString());
                        }
                        return st;
                    }
                };
            }
            case GATHER_SUPPLIES -> {
                int food = Integer.parseInt(o.args.getOrDefault("food", "8"));
                return new FoodTask(food);
            }
            case SURVIVE_NIGHT -> { return new MiscTasks.SurviveNight(); }
            case ASCEND -> { return new com.zmf.ai.mod.task.AscendTask(Integer.parseInt(o.args.getOrDefault("powers", "1"))); }
            case FARM -> { return new HarvestTask(Integer.parseInt(o.args.getOrDefault("count", "24"))); }
            case UPGRADE -> {
                HeroPreset hero = rt.heroes().get(rt.activeHero());
                if (hero != null) {
                    HeroLoadout l = rt.loadout(hero);
                    if (l != null) {
                        for (String item : l.missing(a.inventory())) {
                            int n = l.obtainGoals.getOrDefault(item, 1);
                            return new Sequence("Upgrade: " + item, List.of(new ObtainTask(item, n), new EquipTask(slotFor(rt, item))));
                        }
                    }
                }
                for (String item : List.of("minecraft:iron_sword", "minecraft:iron_chestplate", "minecraft:iron_leggings", "minecraft:iron_helmet",
                        "minecraft:iron_boots", "minecraft:shield", "minecraft:diamond_sword", "minecraft:diamond_chestplate", "minecraft:diamond_pickaxe")) {
                    if (a.count(item) == 0 && !worn(a, item))
                        return new Sequence("Upgrade: " + item, List.of(new ObtainTask(item, 1), new EquipTask(slotFor(rt, item))));
                }
                return new MiscTasks.Wait(20, "Equipment is already upgraded");
            }
            case RETURN_TO_BASE -> { return MiscTasks.returnToBase(a); }
            case FOLLOW_PLAYER -> { return new MiscTasks.Follow(o.arg("player")); }
            case WAIT -> {
                if (o.status == Objective.Status.BLOCKED) return new FailTask(o.title, o.lastError.isEmpty() ? o.requirements : o.lastError);
                return new MiscTasks.Wait(Integer.parseInt(o.args.getOrDefault("ticks", "100")), o.title);
            }
            case PREPARE_FOR -> { return new MiscTasks.Wait(1, o.title); }
            case STOP -> { return null; }
        }
        return new FailTask(o.title, "objective type " + o.type + " is not executable");
    }

    static boolean worn(Agent a, String item) {
        for (var es : new net.minecraft.world.entity.EquipmentSlot[]{net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET, net.minecraft.world.entity.EquipmentSlot.MAINHAND})
            if (Agent.id(a.player().getItemBySlot(es)).equals(item)) return true;
        return Agent.id(a.player().getOffhandItem()).equals(item);
    }

    static Map<String, String> slotFor(ZmfRuntime rt, String item) {
        ItemRecord r = rt.kb() == null ? null : rt.kb().item(item);
        Map<String, String> m = new LinkedHashMap<>();
        if (r == null) return m;
        String slot = switch (r.equipSlot) {
            case HEAD -> "head"; case CHEST -> "chest"; case LEGS -> "legs"; case FEET -> "feet"; case OFFHAND -> "offhand";
            default -> r.attr("attack_damage") > 1 || r.attr("zmf:ranged") > 0 ? "mainhand" : null;
        };
        if (item.endsWith("shield")) slot = "offhand";
        if (slot != null) m.put(slot, item);
        return m;
    }

    static final Map<String, Set<String>> STRUCTURE_SIGNATURES = Map.ofEntries(
            Map.entry("village", Set.of("minecraft:bell")),
            Map.entry("desert_pyramid", Set.of("minecraft:orange_terracotta", "minecraft:chiseled_sandstone")),
            Map.entry("jungle_temple", Set.of("minecraft:chiseled_stone_bricks", "minecraft:tripwire_hook")),
            Map.entry("mineshaft", Set.of("minecraft:rail", "minecraft:cobweb")),
            Map.entry("stronghold", Set.of("minecraft:end_portal_frame", "minecraft:infested_stone_bricks")),
            Map.entry("nether_fortress", Set.of("minecraft:nether_brick_fence", "minecraft:nether_wart")),
            Map.entry("bastion_remnant", Set.of("minecraft:gilded_blackstone", "minecraft:polished_blackstone_bricks")),
            Map.entry("ocean_monument", Set.of("minecraft:prismarine_bricks", "minecraft:sea_lantern")),
            Map.entry("ancient_city", Set.of("minecraft:reinforced_deepslate", "minecraft:sculk_shrieker")),
            Map.entry("trial_chambers", Set.of("minecraft:trial_spawner", "minecraft:vault")),
            Map.entry("trail_ruins", Set.of("minecraft:suspicious_gravel")),
            Map.entry("pillager_outpost", Set.of("minecraft:dark_oak_log", "minecraft:white_wall_banner")),
            Map.entry("woodland_mansion", Set.of("minecraft:dark_oak_planks", "minecraft:white_wool")),
            Map.entry("ruined_portal", Set.of("minecraft:crying_obsidian")),
            Map.entry("shipwreck", Set.of("minecraft:spruce_planks")),
            Map.entry("igloo", Set.of("minecraft:snow_block")));

    /** Hunts edible animals (and harvests mature crops) until enough food items are carried. */
    static final class FoodTask extends Task {
        private final int wanted;
        private Task sub;
        private int explores;
        private final Set<java.util.UUID> unreachable = new java.util.HashSet<>();
        private final Set<net.minecraft.core.BlockPos> pickedBushes = new java.util.HashSet<>();
        FoodTask(int wanted) { this.wanted = wanted; }
        @Override public String describe() { return sub != null ? "Food: " + sub.describe() : "Gather food (" + wanted + ")"; }
        @Override protected Status run(Agent a) {
            int have = a.snapshot().foodItems;
            if (have >= wanted) return Status.SUCCESS;
            if (sub != null) {
                Status s = sub.tick(a);
                if (s == Status.RUNNING) return s;
                sub.stop(a);
                if (s == Status.FAILURE && sub instanceof FightTask f) {
                    unreachable.add(f.target().getUUID());
                    a.rt.feed().log("food", sub.describe() + " failed: " + sub.failure() + " - trying another source");
                }
                boolean collect = s == Status.SUCCESS && sub instanceof FightTask || sub instanceof MineBlockTask || sub instanceof UseBlockTask;
                sub = collect ? new CollectDropsTask(6, 100) : null;
                return Status.RUNNING;
            }
            var crops = a.findBlock(st -> st.getBlock() instanceof CropBlock c && c.isMaxAge(st), 24, 6, null);
            if (crops != null) { sub = new MineBlockTask(crops, true); return Status.RUNNING; }
            // Sweet berry bushes (taiga): right-click a ripe bush to pick berries.
            var bush = a.findBlock(st -> st.getBlock() instanceof net.minecraft.world.level.block.SweetBerryBushBlock
                    && st.getValue(net.minecraft.world.level.block.SweetBerryBushBlock.AGE) >= 2, 32, 8, b -> !pickedBushes.contains(b));
            if (bush != null) {
                pickedBushes.add(bush);
                sub = new UseBlockTask(bush, st -> st.getBlock() instanceof net.minecraft.world.level.block.SweetBerryBushBlock
                        && st.getValue(net.minecraft.world.level.block.SweetBerryBushBlock.AGE) >= 2, "Pick sweet berries");
                return Status.RUNNING;
            }
            Set<String> food = Set.of("minecraft:cow", "minecraft:pig", "minecraft:chicken", "minecraft:sheep", "minecraft:rabbit", "minecraft:mooshroom");
            var animals = a.entities(Animal.class, 48, e -> food.contains(Agent.id(e)) && !e.isBaby() && !unreachable.contains(e.getUUID()));
            if (!animals.isEmpty()) { sub = new FightTask(animals.get(0), true, 20 * 30); return Status.RUNNING; }
            if (explores++ >= 4) return fail("no food sources found nearby");
            sub = new ExploreTask(96);
            return Status.RUNNING;
        }
        @Override public void stop(Agent a) { if (sub != null) sub.stop(a); super.stop(a); }
    }

    /** Harvests mature crops and replants them with the seed they drop. */
    static final class HarvestTask extends Task {
        private final int limit;
        private int harvested;
        private Task sub;
        private net.minecraft.core.BlockPos replantAt;
        private String seed;
        HarvestTask(int limit) { this.limit = limit; }
        @Override public String describe() { return "Farm: harvest and replant (" + harvested + ")"; }
        @Override protected Status run(Agent a) {
            if (sub != null) {
                Status s = sub.tick(a);
                if (s == Status.RUNNING) return s;
                sub.stop(a); sub = null;
                if (replantAt != null && seed != null) {
                    var p = replantAt; replantAt = null;
                    if (a.count(seed) > 0) { sub = new PlaceBlockTask(p, seed); return Status.RUNNING; }
                }
                return Status.RUNNING;
            }
            if (harvested >= limit) return Status.SUCCESS;
            var crop = a.findBlock(st -> st.getBlock() instanceof CropBlock c && c.isMaxAge(st), 24, 6, null);
            if (crop == null) return harvested > 0 ? Status.SUCCESS : fail("no mature crops nearby");
            BlockState st = a.level().getBlockState(crop);
            seed = Agent.id(new net.minecraft.world.item.ItemStack(st.getBlock().asItem()));
            replantAt = crop;
            harvested++;
            sub = new Sequence("Harvest", List.of(new MineBlockTask(crop, true), new CollectDropsTask(4, 60)));
            return Status.RUNNING;
        }
        @Override public void stop(Agent a) { if (sub != null) sub.stop(a); super.stop(a); }
    }
}

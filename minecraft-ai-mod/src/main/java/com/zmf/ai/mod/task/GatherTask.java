package com.zmf.ai.mod.task;

import com.zmf.ai.actiondna.Goal;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.itemdna.GatherRule;
import com.zmf.ai.memorydna.MemoryStore;
import com.zmf.ai.memorydna.WorldMemory;
import com.zmf.ai.mod.Agent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.EntityHitResult;

import java.util.HashSet;
import java.util.Set;

/**
 * Collects raw materials according to an ItemDNA gather rule: mines blocks, harvests mature
 * crops, hunts mobs or shears sheep, picks up the drops and remembers where resources were
 * found. When nothing is in the loaded area it explores outward.
 */
public final class GatherTask extends Task {
    private final GatherRule rule;
    private final String item;
    private final int target;
    private Task sub;
    private int explores;
    private final Set<BlockPos> failed = new HashSet<>();
    private final Set<java.util.UUID> failedMobs = new HashSet<>();
    private boolean collecting;
    private Set<String> family;          // interchangeable items (e.g. every log type)
    private final Set<String> familySources = new HashSet<>();
    private final java.util.Map<String, GatherRule> ruleBySource = new java.util.HashMap<>();

    /** Tags whose members are interchangeable for planning purposes (the planner re-plans after each step). */
    static final Set<String> INTERCHANGEABLE = Set.of("minecraft:logs", "minecraft:stone_tool_materials", "minecraft:stone_crafting_materials");

    private final boolean allowFamily;

    public GatherTask(GatherRule rule, String item, int target) { this(rule, item, target, true); }
    public GatherTask(GatherRule rule, String item, int target, boolean allowFamily) { this.rule = rule; this.item = item; this.target = target; this.allowFamily = allowFamily; }

    @Override public String describe() { return "Gather " + item.replace("minecraft:", "").replace('_', ' ') + " (" + rule.method.name().toLowerCase() + ")" + (sub != null ? " > " + sub.describe() : ""); }

    @Override
    protected Status run(Agent a) {
        if (family == null) initFamily(a);
        if (familyCount(a) >= target) return Status.SUCCESS;
        if (!a.level().dimension().identifier().toString().equals(rule.dimension))
            return fail(item + " is gathered in " + rule.dimension + "; travelling between dimensions is not automated in V0.1.0");
        if (a.freeSlots() == 0 && a.count(item) == 0) return fail("inventory is full");
        if (sub != null) {
            Status s = sub.tick(a);
            if (s == Status.RUNNING) return s;
            sub.stop(a);
            if (s == Status.FAILURE && sub instanceof MineBlockTask) a.rt.feed().log("gather", sub.describe() + " failed: " + sub.failure());
            if (s == Status.FAILURE && sub instanceof FightTask f) { failedMobs.add(f.target().getUUID()); a.rt.feed().log("gather", sub.describe() + " failed: " + sub.failure()); }
            boolean wasCollect = collecting;
            sub = null; collecting = false;
            if (!wasCollect && s == Status.SUCCESS && rule.method != GatherRule.Method.SHEAR) { sub = new CollectDropsTask(6, 120); collecting = true; }
            return Status.RUNNING;
        }
        switch (rule.method) {
            case MINE, HARVEST -> {
                Set<String> src = new HashSet<>(rule.sources);
                src.addAll(familySources);
                boolean fair = !a.rt.isSingleplayer();
                java.util.function.Predicate<net.minecraft.world.level.block.state.BlockState> want = st -> src.contains(Agent.id(st))
                                && (rule.method != GatherRule.Method.HARVEST || !(st.getBlock() instanceof CropBlock c) || c.isMaxAge(st))
                                && a.canHarvest(st)
                                && dimensionOk(a, Agent.id(st));
                java.util.function.Predicate<BlockPos> ok = b -> !failed.contains(b) && (!fair || a.exposed(b)) && !MineBlockTask.lavaBehind(a, b);
                // Prefer sources near our own level (tunnel sideways instead of digging straight down).
                BlockPos feet = a.player().blockPosition();
                BlockPos p = a.findBlock(want, 12, 1, b -> ok.test(b) && b.getY() >= feet.getY() && b.getY() <= feet.getY() + 1);
                if (p == null) p = a.findBlock(want, 48, 24, ok);
                if (p == null) {
                    if (!rule.tool.isEmpty() && !hasTierFor(a)) return fail("needs a " + rule.tool + " of tier " + rule.minTier + "+");
                    return explore(a);
                }
                remember(a, p);
                failed.add(p); // never retry the same block forever
                sub = new MineBlockTask(p, true);
            }
            case KILL, SHEAR -> {
                Set<String> src = new HashSet<>(rule.sources);
                var mobs = a.entities(LivingEntity.class, 48, e -> src.contains(Agent.id(e)) && !failedMobs.contains(e.getUUID())
                        && (rule.method != GatherRule.Method.SHEAR || e instanceof Sheep sh && sh.readyForShearing()));
                if (mobs.isEmpty()) return explore(a);
                LivingEntity e = mobs.get(0);
                if (rule.method == GatherRule.Method.KILL) sub = new FightTask(e, true, 20 * 40);
                else sub = new ShearTask(e);
            }
            default -> { return fail(item + " comes from " + rule.method.name().toLowerCase() + " which is not automated in V0.1.0"); }
        }
        return Status.RUNNING;
    }

    private void initFamily(Agent a) {
        family = new HashSet<>(Set.of(item));
        var rec = a.rt.kb().item(item);
        if (allowFamily && rec != null && rule.method == GatherRule.Method.MINE) {
            for (String tag : rec.tags) {
                if (!INTERCHANGEABLE.contains(tag)) continue;
                for (var other : a.rt.kb().items()) {
                    if (!other.tags.contains(tag) || other.id.equals(item)) continue;
                    for (GatherRule g : a.rt.kb().gatherRulesFor(other.id)) {
                        if (g.method != GatherRule.Method.MINE || g.minTier > rule.minTier) continue;
                        family.add(other.id);
                        familySources.addAll(g.sources);
                        g.sources.forEach(sv -> ruleBySource.put(sv, g));
                    }
                }
            }
        }
        if (family.size() > 1) a.rt.feed().log("gather", "Any of " + family.size() + " interchangeable materials will do for " + item.replace("minecraft:", ""));
    }

    private int familyCount(Agent a) {
        int n = 0;
        var inv = a.inventory();
        for (String f : family) n += inv.getOrDefault(f, 0);
        return n;
    }

    private boolean dimensionOk(Agent a, String blockId) {
        GatherRule g = ruleBySource.getOrDefault(blockId, rule);
        return a.level().dimension().identifier().toString().equals(g.dimension);
    }

    private boolean hasTierFor(Agent a) {
        String suffix = "_" + rule.tool;
        for (String id : a.inventory().keySet()) if (id.endsWith(suffix)) return true;
        return rule.minTier == 0;
    }

    private Status explore(Agent a) {
        if (explores++ >= 4) return fail("no " + String.join("/", rule.sources) + " found after exploring");
        a.rt.feed().log("gather", "No " + item.replace("minecraft:", "") + " source nearby - exploring");
        sub = new ExploreTask(64 + explores * 32);
        return Status.RUNNING;
    }

    private void remember(Agent a, BlockPos p) {
        WorldMemory mem = a.rt.memory();
        if (mem == null) return;
        MemoryStore.remember(mem, item, new WorldMemory.Location(a.level().dimension().identifier().toString(), p.getX(), p.getY(), p.getZ(), System.currentTimeMillis()));
    }

    @Override public void stop(Agent a) { if (sub != null) sub.stop(a); super.stop(a); }

    /** Right-clicks a sheep with shears. */
    static final class ShearTask extends Task {
        private final LivingEntity sheep;
        private NavigateTask nav;
        ShearTask(LivingEntity sheep) { this.sheep = sheep; }
        @Override public String describe() { return "Shear sheep"; }
        @Override protected Status run(Agent a) {
            if (!(sheep instanceof Sheep s) || !s.isAlive() || !s.readyForShearing()) return Status.SUCCESS;
            if (!a.holdItem("minecraft:shears")) return fail("no shears");
            if (a.player().distanceTo(sheep) > a.player().entityInteractionRange() - 0.5) {
                var b = sheep.blockPosition();
                if (nav == null || ticks % 40 == 0) nav = new NavigateTask(Goal.near(new Pos(b.getX(), b.getY(), b.getZ()), 1.5), "sheep", 2);
                if (nav.tick(a) == Status.FAILURE) return fail(nav.failure());
                return ticks > 600 ? fail("could not reach the sheep") : Status.RUNNING;
            }
            a.input.clearMovement();
            a.input.lookAt(sheep.getBoundingBox().getCenter(), 40f);
            if (a.mc.hitResult instanceof EntityHitResult eh && eh.getEntity() == sheep && ticks % 5 == 0)
                a.mc.gameMode.interact(a.player(), sheep, eh, InteractionHand.MAIN_HAND);
            return ticks > 900 ? fail("shearing timed out") : Status.RUNNING;
        }
    }
}

package com.zmf.ai.marvel.smp;

import com.zmf.ai.marvel.MarvelServer;
import com.zmf.ai.marvel.power.PowerEngine;
import com.zmf.ai.marvel.power.PowerProfile;
import com.zmf.ai.marvel.power.Fx;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.tags.FluidTags;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * LivingHumanDNA brain for one AI character. Every second it scores the goals it could pursue,
 * weighting them by its personality and state (health, hunger, tools, time of day, orders from the
 * user, threats to friends). It then runs the winning job against the real world: walking with the
 * vanilla pathfinder, breaking blocks at survival speed with the tool it holds, crafting only from
 * its own inventory with the vanilla recipe amounts, and placing blocks it owns.
 * <p>
 * Failed jobs are remembered per strategy ({@link CharacterProfile#learn}). The job type then cools
 * down and the brain switches to an alternative strategy (for example exploring for trees instead
 * of walking to the nearest log), so it does not repeat the same failure forever.
 */
public final class AiBrain {
    public final AiPlayerEntity self;
    public final CharacterProfile ch;
    private Job job;
    private final Map<String, Long> cooldown = new HashMap<>();
    private final Set<BlockPos> blacklist = new HashSet<>();
    private final Map<String, Boolean> failedBefore = new HashMap<>();
    /** Standing order from a user: follow, protect, gather_wood, mine, build, food, stay. */
    public String order = "";
    public ServerPlayer orderFrom;
    private long orderUntil;
    private long lastChat, lastSocial;
    private LivingEntity lastAttacker;
    private long lastAttackedAt;
    public String lastDecision = "";
    private long lastDuel = -20 * 240;

    AiBrain(AiPlayerEntity self, CharacterProfile ch) { this.self = self; this.ch = ch; }

    // ------------------------------------------------------------------ main loop

    void tick(ServerLevel l) {
        long t = l.getGameTime();
        ch.stats.ticksAlive++;
        if (t % 10 == 3 && self.isInWall()) unbury(l);
        if (job != null) {
            Status s;
            try { s = job.tick(l); } catch (RuntimeException ex) { s = Status.FAILED; job.reason = "error: " + ex.getMessage(); }
            job.ticks++;
            if (s == Status.RUNNING && job.ticks > job.timeout) { s = Status.FAILED; job.reason = "took too long"; }
            if (s != Status.RUNNING) finish(l, s);
        }
        if (t % 20 == 0) decide(l);
        if (t % 40 == 7) equipArmor(l);
        if (t % 200 == 13 && !(job instanceof Fight)) ascend(l);
        self.working = job != null && job.working;
        self.setActivity(job == null ? "Idle" : job.describe());
    }

    private void finish(ServerLevel l, Status s) {
        Job j = job;
        job = null;
        self.getNavigation().stop();
        boolean ok = s == Status.DONE;
        ch.learn(j.strategy, ok);
        if (ok && Boolean.TRUE.equals(failedBefore.remove(j.type))) ch.stats.recoveries++;
        if (!ok) {
            failedBefore.put(j.type, true);
            cooldown.put(j.type, l.getGameTime() + 400 + l.getRandom().nextInt(200));
            ch.remember("Failed to " + j.describe() + ": " + j.reason);
            if (l.getRandom().nextFloat() < 0.35 + ch.trait("humor") * 0.2) say(l, failLine(j));
        } else if (j.onDone != null) j.onDone.run();
    }

    private String failLine(Job j) {
        return switch (j.type) {
            case "wood" -> "No trees reachable here. I'll look somewhere else.";
            case "stone" -> "Couldn't reach any stone. Trying a different way.";
            case "food" -> "Can't find any food around here.";
            case "build" -> "My shelter plan didn't work out: " + j.reason + ".";
            default -> "That didn't work (" + j.reason + "). Rethinking.";
        };
    }

    private boolean cooling(String type, long t) { Long c = cooldown.get(type); return c != null && c > t; }

    /** Utility AI: pick the most valuable goal for this character right now. */
    private void decide(ServerLevel l) {
        long t = l.getGameTime();
        if (!order.isEmpty() && t > orderUntil) order = "";
        LivingEntity threat = nearestThreat(l, 10);
        boolean lowHp = self.getHealth() <= 6;

        // Emergencies interrupt any job.
        if (threat != null && lowHp && !(job instanceof Flee)) { start(new Flee(threat), "flee from " + name(threat)); return; }
        LivingEntity defend = friendUnderAttack(l);
        if (defend != null && !(job instanceof Fight) && !lowHp && ch.trait("loyalty") + ch.trait("courage") > 0.7) {
            start(new Fight(defend), "defend a friend from " + name(defend)); return;
        }
        if (threat != null && !lowHp && !(job instanceof Fight) && !(job instanceof Flee)
                && (ch.trait("courage") > 0.25 || threat.distanceTo(self) < 4)) { start(new Fight(threat), "fight " + name(threat)); return; }
        boolean carriesFood = self.count(st -> st.has(net.minecraft.core.component.DataComponents.FOOD)) > 0;
        if (job != null && !(job instanceof Eat) && !(job instanceof Fight) && self.food <= 8 && carriesFood) { start(new Eat(), "eat before continuing"); return; }
        if (job != null) return;

        Map<String, Double> score = new HashMap<>();
        boolean hasFood = self.count(s -> s.has(net.minecraft.core.component.DataComponents.FOOD)) > 0;
        if (self.food <= 14 && hasFood) score.put("eat", 90.0);
        if (self.food <= 12 && !hasFood && !cooling("food", t)) score.put("food", 60 + (12 - self.food) * 3.0);
        if (!order.isEmpty()) score.put("order:" + order, 75.0);
        boolean woodPick = has(Items.WOODEN_PICKAXE) || stonePick();
        boolean stonePick = stonePick();
        int wood = woodUnits();
        if (!woodPick) score.put(wood >= 3 ? "craft_wood_tools" : "wood", 50.0);
        else if (!stonePick) score.put(self.count(s -> s.is(ItemTags.STONE_TOOL_MATERIALS)) >= 5 ? "craft_stone_tools" : "stone", 40 * (0.6 + ch.trait("ambition")));
        if (woodPick && !has(Items.WOODEN_SWORD) && !has(Items.STONE_SWORD) && !has(Items.IRON_SWORD) && !has(Items.DIAMOND_SWORD) && wood >= 1) score.put("craft_sword", 30 * (0.5 + ch.trait("courage")));
        if (ch.home == null && woodPick) {
            int mats = buildMaterials();
            double w = 35 * (0.5 + 0.5 * ch.trait("creativity") + 0.5 * ch.trait("patience") + (ch.ambition.equals("builder") ? 0.5 : 0));
            score.put(mats >= Shelter.BLOCKS ? "build" : (stonePick && mats < Shelter.BLOCKS ? "stone_for_build" : "wood_for_build"), w);
        }
        boolean night = l.isDarkOutside();
        boolean underground = self.getBlockY() < l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, self.getBlockX(), self.getBlockZ()) - 6;
        if (night && !underground && ch.home != null && self.blockPosition().distSqr(new BlockPos(ch.home[0], ch.home[1], ch.home[2])) > 16) score.put("home", 45.0 * (0.5 + ch.trait("cautiousness")));
        if (t - lastSocial > 2400) score.put("socialize", 18 * (0.4 + ch.trait("friendliness") + 0.5 * ch.trait("cooperation")));
        score.put("explore", 12 * (0.4 + ch.trait("curiosity") + 0.3 * ch.trait("independence")));
        if (stonePick) progressionGoals(score);
        if ("villain".equals(ch.alignment) && ch.pathChosen && t - lastDuel > 20 * 300 && self.getHealth() >= 16 && duelTarget(l) != null)
            score.put("duel", 28 * (0.5 + ch.trait("competitiveness")));
        // Learned strategy memory biases choices: repeatedly failing goals lose priority.
        score.replaceAll((k, v) -> v + Math.max(-15, Math.min(10, ch.memory.strategies.getOrDefault(k, 0))));
        score.keySet().removeIf(k -> cooling(k.startsWith("order:") ? k.substring(6) : k, t));

        String best = null; double bv = -1;
        for (var e : score.entrySet()) if (e.getValue() > bv) { bv = e.getValue(); best = e.getKey(); }
        if (best == null) return;
        Job j = jobFor(l, best);
        if (j != null) start(j, best);
    }

    private Job jobFor(ServerLevel l, String goal) {
        if (goal.startsWith("craft_gear:")) { String id = goal.substring(11); return new CraftJob(goal, List.of(id)); }
        return switch (goal) {
            case "mine_iron" -> new MineOre("iron", Math.max(1, nextIronNeed() - self.count(s -> s.is(Items.IRON_INGOT)) - self.count(s -> s.is(Items.RAW_IRON))));
            case "mine_diamond" -> new MineOre("diamond", Math.max(1, nextDiamondNeed() - self.count(s -> s.is(Items.DIAMOND))));
            case "smelt" -> new Smelt(self.count(s -> s.is(Items.RAW_IRON)));
            case "duel" -> { LivingEntity d = duelTarget(l); if (d == null) yield null; lastDuel = l.getGameTime(); Fight f = new Fight(d); f.duel = true;
                say(l, "You call yourself a hero, " + name(d) + "? Prove it."); MarvelServer.get().history("duel", ch.displayName() + " challenged " + name(d) + " to a duel", List.of(ch.id)); yield f; }
            case "eat" -> new Eat();
            case "food" -> new FindFood();
            case "wood" -> new GatherWood(4);
            case "wood_for_build" -> new GatherWood(Math.min(16, (Shelter.BLOCKS - buildMaterials()) / 4 + 2));
            case "stone", "stone_for_build" -> new MineStone(goal.equals("stone") ? 5 : Math.min(32, Shelter.BLOCKS - buildMaterials() + 2));
            case "craft_wood_tools" -> new CraftJob("craft_wood_tools", List.of("wooden_pickaxe", "wooden_axe"));
            case "craft_stone_tools" -> new CraftJob("craft_stone_tools", List.of("stone_pickaxe", "stone_sword"));
            case "craft_sword" -> new CraftJob("craft_sword", List.of(self.count(s -> s.is(ItemTags.STONE_TOOL_MATERIALS)) >= 2 ? "stone_sword" : "wooden_sword"));
            case "build" -> new Shelter();
            case "home" -> new GoTo("home", new BlockPos(ch.home[0], ch.home[1], ch.home[2]), 2.5);
            case "socialize" -> socialJob(l);
            case "explore" -> new Explore(24 + (int) (ch.trait("curiosity") * 24));
            case "order:follow" -> orderFrom == null ? null : new Follow(orderFrom);
            case "order:protect" -> orderFrom == null ? null : new Follow(orderFrom);
            case "order:stay" -> new Stay();
            case "order:gather_wood" -> new GatherWood(8);
            case "order:mine" -> new MineStone(12);
            case "order:build" -> buildMaterials() >= Shelter.BLOCKS ? new Shelter() : new GatherWood(14);
            case "order:food" -> new FindFood();
            default -> null;
        };
    }

    private void start(Job j, String why) {
        if (job != null) { job.reason = "interrupted"; self.getNavigation().stop(); }
        job = j;
        lastDecision = why;
        ch.memory.objective = j.describe();
    }

    public String status() { return job == null ? "idle" : job.describe(); }

    // ------------------------------------------------------------------ orders and events

    /** A validated order from chat. Unknown intents are refused, never executed as code. */
    public String command(ServerLevel l, ServerPlayer from, String intent) {
        long t = l.getGameTime();
        orderFrom = from;
        switch (intent) {
            case "follow", "protect", "stay", "gather_wood", "mine", "build", "food" -> {
                order = intent; orderUntil = t + 20 * 60 * 5; cooldown.remove(intent); job = null;
                ch.bond(key(from), 1, System.currentTimeMillis());
                return switch (intent) {
                    case "follow" -> "On my way, " + from.getName().getString() + ".";
                    case "protect" -> "I've got your back.";
                    case "stay" -> "I'll wait here.";
                    case "gather_wood" -> "Going to chop some wood. I have " + woodUnits() + " wood so far.";
                    case "mine" -> stonePick() || has(Items.WOODEN_PICKAXE) ? "Heading out to mine stone." : "I need a pickaxe first, so I'll make one.";
                    case "build" -> buildMaterials() >= Shelter.BLOCKS ? "Building a shelter now." : "I need " + (Shelter.BLOCKS - buildMaterials()) + " more blocks, gathering them first.";
                    default -> "Looking for food.";
                };
            }
            case "cancel" -> { order = ""; job = null; return "Okay, back to my own plans."; }
            case "status" -> {
                return "I'm " + status() + ". Health " + Math.round(self.getHealth()) + "/20, food " + self.food + "/20, "
                        + woodUnits() + " wood, " + self.count(s -> s.is(ItemTags.STONE_TOOL_MATERIALS)) + " stone, "
                        + self.count(s -> s.is(Items.IRON_INGOT)) + " iron, " + self.count(s -> s.is(Items.DIAMOND)) + " diamonds, best pickaxe " + bestPickaxe()
                        + (ch.pathChosen ? ", sworn " + ch.alignment : "")
                        + (ch.home == null ? ", no home yet." : ", home at " + ch.home[0] + " " + ch.home[1] + " " + ch.home[2] + ".");
            }
            default -> { return null; }
        }
    }

    /** Hands the requesting player real items from the inventory. */
    public String give(ServerLevel l, ServerPlayer to, String what) {
        Predicate<ItemStack> p = switch (what) {
            case "wood", "logs", "log" -> s -> s.is(ItemTags.LOGS) || s.is(ItemTags.PLANKS);
            case "stone", "cobblestone" -> s -> s.is(ItemTags.STONE_TOOL_MATERIALS);
            case "food" -> s -> s.has(net.minecraft.core.component.DataComponents.FOOD);
            default -> s -> BuiltInRegistries.ITEM.getKey(s.getItem()).getPath().contains(what.replace(' ', '_'));
        };
        double aff = ch.relation(key(to)).affinity;
        for (int i = 0; i < self.inventory.getContainerSize(); i++) {
            ItemStack s = self.inventory.getItem(i);
            if (s.isEmpty() || !p.test(s)) continue;
            int n = aff < -20 ? 0 : Math.max(1, (int) Math.ceil(s.getCount() * (aff > 30 ? 1.0 : 0.5)));
            if (n == 0) return "Why would I help you?";
            ItemStack out = self.inventory.removeItem(i, n);
            String name = out.getCount() + " " + out.getHoverName().getString();
            if (!to.getInventory().add(out)) self.spawnAtLocation(l, out);
            ch.bond(key(to), 2, System.currentTimeMillis());
            ch.remember("Gave " + name + " to " + to.getName().getString());
            return "Here, take " + name + ".";
        }
        return "I don't have any " + what + " right now.";
    }

    void onHurt(ServerLevel l, DamageSource src) {
        if (src.getEntity() instanceof LivingEntity att && att != self) {
            lastAttacker = att; lastAttackedAt = l.getGameTime();
            if (att instanceof Player || att instanceof AiPlayerEntity) {
                ch.bond(keyOf(att), -8, System.currentTimeMillis());
                if (l.getRandom().nextFloat() < 0.5) say(l, ch.trait("humor") > 0.6 ? "Hey! Watch it!" : "Why did you hit me?");
            }
        }
    }

    void onDeath(ServerLevel l, DamageSource src) {
        ch.stats.deaths++;
        String by = src.getEntity() == null ? src.getMsgId() : name(src.getEntity());
        ch.remember("Died (" + by + ")");
        ch.learn("survive", false);
        MarvelServer.get().history("death", ch.displayName() + " died (" + by + ")", List.of(ch.id));
        SmpManager.get().scheduleRespawn(l, ch, self);
    }

    void onKill(ServerLevel l, LivingEntity victim) {
        ch.stats.mobsKilled++;
        if (victim instanceof Enemy) self.xp += 5;
    }

    // ------------------------------------------------------------------ chat

    public void say(ServerLevel l, String text) {
        long now = l.getGameTime();
        if (now - lastChat < 40) return;
        lastChat = now;
        ch.stats.chats++;
        SmpManager.get().chat(l, ch, text);
    }

    private Job socialJob(ServerLevel l) {
        lastSocial = l.getGameTime();
        LivingEntity best = null; double bestAff = -1e9;
        for (AiPlayerEntity o : l.getEntitiesOfClass(AiPlayerEntity.class, self.getBoundingBox().inflate(32), e -> e != self && e.isAlive())) {
            double a = ch.relation(o.characterId()).affinity + l.getRandom().nextDouble() * 20;
            if (a > bestAff) { bestAff = a; best = o; }
        }
        for (ServerPlayer p : l.players()) if (p.distanceTo(self) < 32) {
            double a = ch.relation(key(p)).affinity + 10 + l.getRandom().nextDouble() * 20;
            if (a > bestAff) { bestAff = a; best = p; }
        }
        return best == null ? null : new Socialize(best);
    }

    // ------------------------------------------------------------------ helpers

    static String key(Player p) { return "player-" + p.getUUID(); }
    static String keyOf(LivingEntity e) { return e instanceof AiPlayerEntity a ? a.characterId() : e instanceof Player p ? key(p) : e.getStringUUID(); }
    static String name(net.minecraft.world.entity.Entity e) { return e.getDisplayName().getString(); }

    boolean has(Item i) { return self.count(s -> s.is(i)) > 0 || self.getMainHandItem().is(i); }
    boolean stonePick() { return has(Items.STONE_PICKAXE) || has(Items.IRON_PICKAXE) || has(Items.DIAMOND_PICKAXE); }
    boolean ironPick() { return has(Items.IRON_PICKAXE) || has(Items.DIAMOND_PICKAXE); }

    int woodUnits() { return self.count(s -> s.is(ItemTags.LOGS)) * 4 + self.count(s -> s.is(ItemTags.PLANKS)); }

    int buildMaterials() {
        return self.count(s -> s.is(ItemTags.LOGS)) * 4 + self.count(s -> s.is(ItemTags.PLANKS))
                + self.count(s -> s.is(Items.COBBLESTONE) || s.is(Items.COBBLED_DEEPSLATE) || s.is(Items.DIRT));
    }

    private LivingEntity nearestThreat(ServerLevel l, double r) {
        LivingEntity best = null; double bd = r * r;
        for (LivingEntity e : l.getEntitiesOfClass(LivingEntity.class, self.getBoundingBox().inflate(r), e -> e.isAlive() && e != self)) {
            boolean hostile = e instanceof Enemy && !(e instanceof net.minecraft.world.entity.monster.Creeper c && c.getSwellDir() <= 0 && e.distanceTo(self) > 6);
            if (e instanceof AiPlayerEntity a && ch.relation(a.characterId()).affinity <= -60) hostile = true;
            if (e == lastAttacker && self.level().getGameTime() - lastAttackedAt < 200) hostile = true;
            if (!hostile || !self.hasLineOfSight(e)) continue;
            double d = e.distanceToSqr(self);
            if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    private LivingEntity friendUnderAttack(ServerLevel l) {
        for (LivingEntity f : l.getEntitiesOfClass(LivingEntity.class, self.getBoundingBox().inflate(16),
                e -> (e instanceof Player || e instanceof AiPlayerEntity || (isHero() && e instanceof net.minecraft.world.entity.npc.villager.AbstractVillager)) && e != self && e.isAlive())) {
            double aff = ch.relation(keyOf(f)).affinity;
            boolean protecting = "protect".equals(order) && f == orderFrom;
            boolean heroDuty = isHero() && aff > -20; // a declared hero protects people it isn't hostile to
            if (aff < 30 && !protecting && !heroDuty) continue;
            LivingEntity att = f.getLastHurtByMob();
            if (att != null && att.isAlive() && att != self && f.tickCount - f.getLastHurtByMobTimestamp() < 100 && att.distanceTo(self) < 16) return att;
        }
        return null;
    }

    /** Puts the best tool for the block (or weapon) in the main hand, swapping with the inventory. */
    void equipFor(BlockState state) {
        int best = -1; float bs = self.getMainHandItem().getDestroySpeed(state);
        for (int i = 0; i < self.inventory.getContainerSize(); i++) {
            float sp = self.inventory.getItem(i).getDestroySpeed(state);
            if (sp > bs) { bs = sp; best = i; }
        }
        if (best >= 0) swapToHand(best);
    }

    void equipWeapon() {
        int best = -1; double bd = damageOf(self.getMainHandItem());
        for (int i = 0; i < self.inventory.getContainerSize(); i++) {
            double d = damageOf(self.inventory.getItem(i));
            if (d > bd) { bd = d; best = i; }
        }
        if (best >= 0) swapToHand(best);
    }

    private static double damageOf(ItemStack s) {
        String id = BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
        double base = id.endsWith("_sword") ? 4 : id.endsWith("_axe") ? 3.5 : 0;
        if (base == 0) return 0;
        return base + (id.startsWith("netherite") ? 4 : id.startsWith("diamond") ? 3 : id.startsWith("iron") ? 2 : id.startsWith("stone") ? 1 : 0);
    }

    private void swapToHand(int slot) {
        ItemStack hand = self.getMainHandItem().copy();
        ItemStack tool = self.inventory.removeItemNoUpdate(slot);
        self.setItemSlot(EquipmentSlot.MAINHAND, tool);
        if (!hand.isEmpty()) self.inventory.setItem(slot, hand);
    }

    BlockPos findBlock(ServerLevel l, int r, int dy, Predicate<BlockState> p) {
        BlockPos c = self.blockPosition();
        BlockPos best = null; double bd = Double.MAX_VALUE;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = -dy; y <= dy; y++) for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
            m.set(c.getX() + x, c.getY() + y, c.getZ() + z);
            if (!l.isLoaded(m) || blacklist.contains(m)) continue;
            BlockState s = l.getBlockState(m);
            if (!p.test(s) || !exposed(l, m)) continue;
            double d = x * x + z * z + y * y * 2.0;
            if (d < bd) { bd = d; best = m.immutable(); }
        }
        return best;
    }

    private static boolean exposed(ServerLevel l, BlockPos p) {
        for (Direction d : Direction.values()) if (!l.getBlockState(p.relative(d)).isSolidRender()) return true;
        return false;
    }

    // ------------------------------------------------------------------ recipes (vanilla amounts)

    /** The vanilla shaped-recipe costs the AI uses; it crafts only from what it really carries. */
    static final Map<String, Recipe> RECIPES = new HashMap<>();
    record Recipe(String out, int count, int planks, int sticks, int stone, int iron, int diamond, boolean table) {}
    static {
        RECIPES.put("stick", new Recipe("stick", 4, 2, 0, 0, 0, 0, false));
        RECIPES.put("crafting_table", new Recipe("crafting_table", 1, 4, 0, 0, 0, 0, false));
        RECIPES.put("wooden_pickaxe", new Recipe("wooden_pickaxe", 1, 3, 2, 0, 0, 0, true));
        RECIPES.put("wooden_axe", new Recipe("wooden_axe", 1, 3, 2, 0, 0, 0, true));
        RECIPES.put("wooden_sword", new Recipe("wooden_sword", 1, 2, 1, 0, 0, 0, true));
        RECIPES.put("stone_pickaxe", new Recipe("stone_pickaxe", 1, 0, 2, 3, 0, 0, true));
        RECIPES.put("stone_axe", new Recipe("stone_axe", 1, 0, 2, 3, 0, 0, true));
        RECIPES.put("stone_sword", new Recipe("stone_sword", 1, 0, 1, 2, 0, 0, true));
        RECIPES.put("furnace", new Recipe("furnace", 1, 0, 0, 8, 0, 0, true));
        // Iron and diamond gear: vanilla ingredient counts.
        for (String m : List.of("iron", "diamond")) {
            boolean ir = m.equals("iron");
            RECIPES.put(m + "_pickaxe", new Recipe(m + "_pickaxe", 1, 0, 2, 0, ir ? 3 : 0, ir ? 0 : 3, true));
            RECIPES.put(m + "_sword", new Recipe(m + "_sword", 1, 0, 1, 0, ir ? 2 : 0, ir ? 0 : 2, true));
            RECIPES.put(m + "_axe", new Recipe(m + "_axe", 1, 0, 2, 0, ir ? 3 : 0, ir ? 0 : 3, true));
            int[] armor = {5, 8, 7, 4};
            String[] part = {"helmet", "chestplate", "leggings", "boots"};
            for (int i = 0; i < 4; i++) RECIPES.put(m + "_" + part[i], new Recipe(m + "_" + part[i], 1, 0, 0, 0, ir ? armor[i] : 0, ir ? 0 : armor[i], true));
        }
    }

    /** Converts logs to matching planks (1 log -> 4 planks), as the 2x2 grid does. */
    boolean logsToPlanks(int planksNeeded) {
        while (self.count(s -> s.is(ItemTags.PLANKS)) < planksNeeded) {
            ItemStack log = null;
            for (int i = 0; i < self.inventory.getContainerSize(); i++) if (self.inventory.getItem(i).is(ItemTags.LOGS)) { log = self.inventory.getItem(i); break; }
            if (log == null) return false;
            final Item logItem = log.getItem();
            Item planks = planksFor(logItem);
            self.remove(s -> s.is(ItemTags.LOGS) && s.getItem() == logItem, 1);
            self.inventory.addItem(new ItemStack(planks, 4));
            ch.stats.itemsCrafted += 4;
        }
        return true;
    }

    static Item planksFor(Item log) {
        String id = BuiltInRegistries.ITEM.getKey(log).getPath().replace("stripped_", "").replace("_log", "").replace("_wood", "").replace("_stem", "").replace("_hyphae", "");
        Item p = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(id + "_planks"));
        return p == null || p == Items.AIR ? Items.OAK_PLANKS : p;
    }

    /** Crafts one item. Returns null on success or what is missing. */
    String craft(ServerLevel l, String id) {
        Recipe r = RECIPES.get(id);
        if (r == null) return "no recipe for " + id;
        if (r.table && !tableNearby(l)) {
            if (!has(Items.CRAFTING_TABLE)) { String e = craft(l, "crafting_table"); if (e != null) return e; }
            BlockPos at = placeSpot(l);
            if (at == null) return "no room for a crafting table";
            self.remove(s -> s.is(Items.CRAFTING_TABLE), 1);
            l.setBlock(at, Blocks.CRAFTING_TABLE.defaultBlockState(), 3);
            ch.stats.blocksPlaced++;
        }
        int sticksHave = self.count(s -> s.is(Items.STICK));
        if (sticksHave < r.sticks) { String e = craft(l, "stick"); if (e != null) return "sticks: " + e; }
        if (r.planks > 0 && !logsToPlanks(r.planks)) return "need " + r.planks + " planks";
        if (r.stone > 0 && self.count(s -> s.is(ItemTags.STONE_TOOL_MATERIALS)) < r.stone) return "need " + r.stone + " cobblestone";
        if (r.iron > 0 && self.count(s -> s.is(Items.IRON_INGOT)) < r.iron) return "need " + r.iron + " iron ingots";
        if (r.diamond > 0 && self.count(s -> s.is(Items.DIAMOND)) < r.diamond) return "need " + r.diamond + " diamonds";
        self.remove(s -> s.is(ItemTags.PLANKS), r.planks);
        self.remove(s -> s.is(Items.STICK), r.sticks);
        self.remove(s -> s.is(ItemTags.STONE_TOOL_MATERIALS), r.stone);
        self.remove(s -> s.is(Items.IRON_INGOT), r.iron);
        self.remove(s -> s.is(Items.DIAMOND), r.diamond);
        Item out = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(id));
        ItemStack rest = self.inventory.addItem(new ItemStack(out, r.count));
        if (!rest.isEmpty()) self.spawnAtLocation(l, rest);
        ch.stats.itemsCrafted += r.count;
        if (!ch.stats.crafted.contains(id)) {
            ch.stats.crafted.add(id);
            if (id.endsWith("pickaxe") || id.startsWith("diamond")) MarvelServer.get().history("craft", ch.displayName() + " crafted their first " + id.replace('_', ' '), List.of(ch.id));
        }
        self.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
        return null;
    }

    private boolean tableNearby(ServerLevel l) {
        for (BlockPos p : BlockPos.betweenClosed(self.blockPosition().offset(-4, -2, -4), self.blockPosition().offset(4, 2, 4)))
            if (l.getBlockState(p).is(Blocks.CRAFTING_TABLE)) return true;
        return false;
    }

    private BlockPos placeSpot(ServerLevel l) {
        BlockPos c = self.blockPosition();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos p = c.relative(d);
            if (l.getBlockState(p).canBeReplaced() && l.getBlockState(p.below()).isSolidRender() && l.getBlockState(p.above()).isAir()) return p;
        }
        // in a narrow tunnel or staircase: any free spot with a floor within two blocks (not where it stands)
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-2, -1, -2), c.offset(2, 1, 2))) {
            if (p.equals(c) || p.equals(c.above())) continue;
            if (l.getBlockState(p).isAir() && l.getBlockState(p.below()).isSolidRender()) return p.immutable();
        }
        return null;
    }

    // ------------------------------------------------------------------ jobs

    enum Status { RUNNING, DONE, FAILED }

    abstract class Job {
        final String type; String strategy; int ticks; int timeout = 20 * 120; String reason = ""; boolean working; Runnable onDone;
        Job(String type, String strategy) { this.type = type; this.strategy = strategy; }
        abstract Status tick(ServerLevel l);
        abstract String describe();
    }

    /** Walks to a position; fails when the pathfinder cannot reach it or the AI stops making progress. */
    final class Walker {
        BlockPos target; double reach; int stuck; double bestDist = Double.MAX_VALUE; int repath;
        Walker(BlockPos target, double reach) { this.target = target; this.reach = reach; }
        Status step(ServerLevel l) {
            double d = Math.sqrt(self.distanceToSqr(Vec3.atCenterOf(target)));
            if (d <= reach) { self.getNavigation().stop(); return Status.DONE; }
            if (d < bestDist - 0.3) { bestDist = d; stuck = 0; } else if (++stuck > 100) return Status.FAILED;
            if (repath-- <= 0 || self.getNavigation().isDone()) {
                repath = 40;
                Path p = self.getNavigation().createPath(target, 1);
                if (p == null) return Status.FAILED;
                self.getNavigation().moveTo(p, 1.3);
            }
            return Status.RUNNING;
        }
    }

    /** Breaks a block at survival speed with the held tool; drops only what the tool may harvest. */
    final class Breaker {
        final BlockPos pos; float progress; int lastStage = -1;
        Breaker(BlockPos pos) { this.pos = pos; }
        Status step(ServerLevel l) {
            BlockState s = l.getBlockState(pos);
            if (s.isAir()) return Status.DONE;
            float hard = s.getDestroySpeed(l, pos);
            if (hard < 0) return Status.FAILED;
            if (ticks0 == 0) equipFor(s);
            ticks0++;
            ItemStack tool = self.getMainHandItem();
            boolean canHarvest = !s.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(s);
            float speed = tool.getDestroySpeed(s);
            progress += hard == 0 ? 1 : speed / hard / (canHarvest ? 30f : 100f);
            self.getLookControl().setLookAt(Vec3.atCenterOf(pos));
            if (ticks0 % 5 == 0) self.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
            int stage = (int) (progress * 10);
            if (stage != lastStage) { l.destroyBlockProgress(self.getId(), pos, Math.min(9, stage)); lastStage = stage; }
            if (progress < 1) return Status.RUNNING;
            l.destroyBlockProgress(self.getId(), pos, -1);
            if (canHarvest) Block.dropResources(s, l, pos, l.getBlockEntity(pos), self, tool);
            l.removeBlock(pos, false);
            l.levelEvent(2001, pos, Block.getId(s));
            if (!tool.isEmpty() && tool.isDamageableItem()) tool.hurtAndBreak(1, self, EquipmentSlot.MAINHAND);
            ch.stats.blocksMined++;
            return Status.DONE;
        }
        int ticks0;
    }

    /** Gathers until a target count is held: walk to block, break it, collect the drops. */
    abstract class Gather extends Job {
        Walker walk; Breaker brk; BlockPos target; int collectTicks; int misses;
        Gather(String type, String strategy) { super(type, strategy); working = true; timeout = 20 * 150; }
        abstract boolean enough();
        abstract BlockPos find(ServerLevel l);
        Status tick(ServerLevel l) {
            if (enough()) return Status.DONE;
            if (collectTicks > 0) { collectTicks--; if (collectTicks == 0 && target != null) self.getNavigation().moveTo(target.getX() + .5, target.getY(), target.getZ() + .5, 1.2); return Status.RUNNING; }
            if (target == null) {
                target = find(l);
                if (target == null) { reason = "nothing reachable nearby"; return Status.FAILED; }
                walk = new Walker(target, 3.2); brk = null;
            }
            if (brk == null) {
                Status w = walk.step(l);
                if (w == Status.FAILED) { blacklist.add(target); target = null; if (++misses > 4) { reason = "could not reach any target"; return Status.FAILED; } return Status.RUNNING; }
                if (w == Status.DONE) brk = new Breaker(target);
                return Status.RUNNING;
            }
            Status b = brk.step(l);
            if (b == Status.FAILED) { blacklist.add(target); target = null; return Status.RUNNING; }
            if (b == Status.DONE) { collectTicks = 12; BlockPos was = target; target = null; self.getNavigation().moveTo(was.getX() + .5, was.getY(), was.getZ() + .5, 1.2); }
            return Status.RUNNING;
        }
    }

    final class GatherWood extends Gather {
        final int want; final int startLogs;
        GatherWood(int logs) { super("wood", "nearest_log"); want = logs; startLogs = self.count(s -> s.is(ItemTags.LOGS)); }
        boolean enough() { return self.count(s -> s.is(ItemTags.LOGS)) >= startLogs + want; }
        BlockPos find(ServerLevel l) { return findBlock(l, 20, 10, s -> s.is(BlockTags.LOGS)); }
        String describe() { return "gathering wood (" + (self.count(s -> s.is(ItemTags.LOGS)) - startLogs) + "/" + want + " logs)"; }
    }

    final class MineStone extends Gather {
        final int want; int dug;
        MineStone(int want) { super("stone", "exposed_stone"); this.want = want; }
        boolean enough() { return self.count(s -> s.is(ItemTags.STONE_TOOL_MATERIALS)) >= want; }
        BlockPos find(ServerLevel l) {
            if (!has(Items.WOODEN_PICKAXE) && !stonePick()) return null;
            BlockPos p = findBlock(l, 16, 8, s -> s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.COBBLESTONE));
            if (p != null) return p;
            // Recovery strategy: dig a staircase down (never straight down) until stone shows up.
            strategy = "staircase";
            if (dug++ > 24) return null;
            Direction f = self.getDirection();
            BlockPos base = self.blockPosition().relative(f);
            for (BlockPos q : List.of(base.above(), base, base.below()))
                if (!l.getBlockState(q).isAir() && l.getBlockState(q).getDestroySpeed(l, q) >= 0 && l.getFluidState(q).isEmpty()) return q;
            return null;
        }
        String describe() { return "mining stone (" + self.count(s -> s.is(ItemTags.STONE_TOOL_MATERIALS)) + "/" + want + ")"; }
    }

    final class CraftJob extends Job {
        final List<String> items;
        CraftJob(String type, List<String> items) { super(type, "craft"); this.items = items; }
        Status tick(ServerLevel l) {
            if (ticks < 10) return Status.RUNNING; // crafting takes a moment
            for (String i : items) {
                if (has(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(i)))) continue;
                String err = craft(l, i);
                if (err != null) { reason = err; return Status.FAILED; }
                if (i.contains("pickaxe") && l.getRandom().nextFloat() < 0.6) say(l, "Made a " + i.replace('_', ' ') + "!");
            }
            return Status.DONE;
        }
        String describe() { return "crafting " + String.join(", ", items).replace('_', ' '); }
    }

    final class Eat extends Job {
        Eat() { super("eat", "eat"); timeout = 60; }
        Status tick(ServerLevel l) {
            if (ticks < 32) { if (ticks % 4 == 0) self.playSound(net.minecraft.sounds.SoundEvents.GENERIC_EAT.value(), 0.4f, 1f); return Status.RUNNING; }
            String n = self.eatBest();
            if (n == null) { reason = "no food"; return Status.FAILED; }
            ch.stats.foodEaten++;
            return Status.DONE;
        }
        String describe() { return "eating"; }
    }

    /** Hunts a passive animal or harvests ripe crops/berries, then collects the food. */
    final class FindFood extends Job {
        LivingEntity prey; Walker walk; int attackCd; BlockPos crop; Breaker brk; int collect;
        Walker scout; int legs; // nothing nearby: walk to a new area (up to 3 legs of ~40 blocks) and search again
        FindFood() { super("food", "hunt"); working = true; timeout = 20 * 180; }
        Status tick(ServerLevel l) {
            if (self.count(s -> s.has(net.minecraft.core.component.DataComponents.FOOD)) > 0) return Status.DONE;
            if (collect > 0) { collect--; return Status.RUNNING; }
            if (prey == null && crop == null && scout != null && ticks % 20 != 0) { // searching is throttled while walking
                if (scout.step(l) != Status.RUNNING) scout = null;
                return Status.RUNNING;
            }
            if (prey == null && crop == null) {
                crop = findBlock(l, 14, 4, s -> (s.getBlock() instanceof CropBlock c && c.isMaxAge(s)) || (s.is(Blocks.SWEET_BERRY_BUSH) && s.getValue(SweetBerryBushBlock.AGE) >= 2));
                if (crop != null) { strategy = "harvest"; walk = new Walker(crop, 3); }
                else {
                    prey = l.getEntitiesOfClass(Animal.class, self.getBoundingBox().inflate(24), a -> a.isAlive() && !a.isBaby()
                            && !BuiltInRegistries.ENTITY_TYPE.getKey(a.getType()).getPath().matches("wolf|cat|horse|donkey|mule|llama|parrot|fox|axolotl|frog|bee|camel|sniffer|turtle|armadillo|goat|ocelot|panda|polar_bear|strider|hoglin|happy_ghast|nautilus"))
                            .stream().min((a, b) -> Double.compare(a.distanceToSqr(self), b.distanceToSqr(self))).orElse(null);
                    if (prey == null) {
                        if (scout == null) {
                            if (legs >= 3) { reason = "no animals or ripe crops found after searching three areas"; return Status.FAILED; }
                            double a = l.getRandom().nextDouble() * Math.PI * 2;
                            BlockPos t = self.blockPosition().offset((int) (Math.cos(a) * 40), 0, (int) (Math.sin(a) * 40));
                            scout = new Walker(l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, t), 4);
                            legs++;
                            strategy = "scout";
                            if (legs == 1) say(l, "Nothing to eat around here. I'll look further out.");
                        }
                        Status w = scout.step(l);
                        if (w != Status.RUNNING) scout = null; // arrived or blocked: search here, then pick a new direction
                        return Status.RUNNING;
                    }
                    scout = null;
                    strategy = "hunt";
                }
            }
            if (crop != null) {
                if (brk == null) {
                    Status w = walk.step(l);
                    if (w == Status.FAILED) { blacklist.add(crop); crop = null; return Status.RUNNING; }
                    if (w == Status.DONE) {
                        BlockState s = l.getBlockState(crop);
                        if (s.is(Blocks.SWEET_BERRY_BUSH)) {
                            int n = 1 + l.getRandom().nextInt(2) + (s.getValue(SweetBerryBushBlock.AGE) == 3 ? 1 : 0);
                            Block.popResource(l, crop, new ItemStack(Items.SWEET_BERRIES, n));
                            l.setBlock(crop, s.setValue(SweetBerryBushBlock.AGE, 1), 2);
                            self.playSound(net.minecraft.sounds.SoundEvents.SWEET_BERRY_BUSH_PICK_BERRIES, 1f, 1f);
                            collect = 15; crop = null;
                            return Status.RUNNING;
                        }
                        brk = new Breaker(crop);
                    }
                    return Status.RUNNING;
                }
                Status b = brk.step(l);
                if (b != Status.RUNNING) { BlockPos was = crop; crop = null; brk = null; collect = 15; self.getNavigation().moveTo(was.getX() + .5, was.getY(), was.getZ() + .5, 1.2); }
                return Status.RUNNING;
            }
            if (!prey.isAlive()) { onKill(l, prey); Vec3 at = prey.position(); prey = null; collect = 25; self.getNavigation().moveTo(at.x, at.y, at.z, 1.2); return Status.RUNNING; }
            equipWeapon();
            if (self.distanceTo(prey) > 2.2) { if (ticks % 10 == 0) self.getNavigation().moveTo(prey, 1.35); }
            else if (attackCd-- <= 0) { self.lookAt(EntityAnchorArgument.Anchor.EYES, prey.getEyePosition()); self.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true); self.doHurtTarget(l, prey); attackCd = 12; }
            return Status.RUNNING;
        }
        String describe() { return crop != null ? "harvesting food" : prey != null ? "hunting " + name(prey) : scout != null ? "searching further for food" : "looking for food"; }
    }

    /** Melee combat plus any active powers the character may use. */
    final class Fight extends Job {
        final LivingEntity target; int attackCd;
        boolean duel;
        Fight(LivingEntity t) { super("fight", "melee"); target = t; timeout = 20 * 40; working = true; }
        Status tick(ServerLevel l) {
            // Fights between AI players (duels, quarrels) are never to the death: the loser yields.
            if (target instanceof AiPlayerEntity && target.isAlive() && target.getHealth() <= 6) {
                say(l, duel ? "Yield, " + name(target) + ". That's enough for today." : "Stand down. We're done here.");
                if (duel) MarvelServer.get().history("duel", ch.displayName() + " won a duel against " + name(target), List.of(ch.id));
                ch.bond(keyOf(target), -5, System.currentTimeMillis());
                return Status.DONE;
            }
            if (duel && self.getHealth() <= 8) { reason = "lost the duel"; say(l, "Fine... you win this time."); return Status.FAILED; }
            if (!target.isAlive()) { onKill(l, target); if (l.getRandom().nextFloat() < 0.3) say(l, ch.trait("humor") > 0.6 ? "That one won't bother us again." : "Threat cleared."); return Status.DONE; }
            if (target.distanceTo(self) > 24) { reason = "target escaped"; return Status.FAILED; }
            if (self.getHealth() <= 5) { reason = "too hurt to keep fighting"; return Status.FAILED; }
            equipWeapon();
            self.setTarget(target);
            usePower(l);
            if (self.distanceTo(target) > 2.4) { if (ticks % 8 == 0) self.getNavigation().moveTo(target, 1.4); }
            else if (attackCd-- <= 0) {
                self.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
                self.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
                self.doHurtTarget(l, target);
                attackCd = 12;
            }
            return Status.RUNNING;
        }
        private void usePower(ServerLevel l) {
            if (ticks % 20 != 0) return;
            MarvelServer ms = MarvelServer.get();
            PowerProfile p = ms.profileOf(self);
            if (p == null) return;
            PowerEngine eng = ms.engine();
            for (String id : p.wheel) {
                var d = com.zmf.ai.marvel.MarvelData.get().power(id);
                if (d == null || !d.active() || !p.aiMayUse(id) || eng.cooldownLeft(self, p, id) > 0 || self.distanceTo(target) > d.range()) continue;
                if (id.equals("teleport") || id.equals("power_fusion")) continue;
                self.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
                if (eng.cast(self, p, id) == null) { strategy = "power:" + id; return; }
            }
        }
        String describe() { return "fighting " + name(target); }
    }

    final class Flee extends Job {
        final LivingEntity from;
        Flee(LivingEntity from) { super("flee", "run"); this.from = from; timeout = 20 * 12; }
        Status tick(ServerLevel l) {
            if (!from.isAlive() || from.distanceTo(self) > 16) return Status.DONE;
            if (ticks % 10 == 0) {
                Vec3 away = self.position().subtract(from.position()).normalize().scale(10).add(self.position());
                self.getNavigation().moveTo(away.x, away.y, away.z, 1.5);
            }
            if (ticks == 1 && l.getRandom().nextFloat() < 0.5) say(l, "Falling back, I'm hurt!");
            return Status.RUNNING;
        }
        String describe() { return "retreating from " + name(from); }
    }

    final class Follow extends Job {
        final ServerPlayer who;
        Follow(ServerPlayer who) { super("follow", "follow"); this.who = who; timeout = 20 * 60; }
        Status tick(ServerLevel l) {
            if (!who.isAlive() || who.level() != l) return Status.DONE;
            if (self.distanceTo(who) > 4 && ticks % 10 == 0) self.getNavigation().moveTo(who, 1.4);
            if (self.distanceTo(who) > 48) { self.teleportTo(who.getX(), who.getY(), who.getZ()); }
            return ticks > timeout - 2 ? Status.DONE : Status.RUNNING;
        }
        String describe() { return ("protect".equals(order) ? "guarding " : "following ") + who.getName().getString(); }
    }

    final class Stay extends Job {
        Stay() { super("stay", "stay"); timeout = 20 * 60; }
        Status tick(ServerLevel l) { self.getNavigation().stop(); return ticks > timeout - 2 ? Status.DONE : Status.RUNNING; }
        String describe() { return "waiting here"; }
    }

    final class GoTo extends Job {
        final Walker w; final String what;
        GoTo(String what, BlockPos p, double reach) { super("go_" + what, "path"); w = new Walker(p, reach); this.what = what; timeout = 20 * 60; }
        Status tick(ServerLevel l) { Status s = w.step(l); if (s == Status.FAILED) reason = "no path"; return s; }
        String describe() { return "going " + what; }
    }

    final class Explore extends Job {
        Walker w;
        Explore(int dist) {
            super("explore", "random_walk");
            double a = self.getRandom().nextDouble() * Math.PI * 2;
            BlockPos c = self.blockPosition();
            BlockPos t = new BlockPos(c.getX() + (int) (Math.cos(a) * dist), c.getY(), c.getZ() + (int) (Math.sin(a) * dist));
            t = self.level().getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, t);
            w = new Walker(t, 3); timeout = 20 * 40;
        }
        Status tick(ServerLevel l) {
            Status s = w.step(l);
            if (s == Status.FAILED) { reason = "blocked"; }
            if (ticks % 40 == 0) rememberResources(l);
            return s;
        }
        String describe() { return "exploring"; }
    }

    private void rememberResources(ServerLevel l) {
        BlockPos log = findBlock(l, 12, 6, s -> s.is(BlockTags.LOGS));
        if (log != null) { ch.memory.locations.put("trees", new int[]{log.getX(), log.getY(), log.getZ()}); ch.memory.resourcesSeen.merge("trees", 1, Integer::sum); }
        BlockPos stone = findBlock(l, 10, 6, s -> s.is(BlockTags.BASE_STONE_OVERWORLD));
        if (stone != null) { ch.memory.locations.put("stone", new int[]{stone.getX(), stone.getY(), stone.getZ()}); ch.memory.resourcesSeen.merge("stone", 1, Integer::sum); }
    }

    final class Socialize extends Job {
        final LivingEntity other;
        Socialize(LivingEntity o) { super("socialize", "talk"); other = o; timeout = 20 * 30; }
        Status tick(ServerLevel l) {
            if (!other.isAlive()) return Status.DONE;
            if (self.distanceTo(other) > 3.5) { if (ticks % 10 == 0) self.getNavigation().moveTo(other, 1.2); return Status.RUNNING; }
            self.getLookControl().setLookAt(other);
            String k = keyOf(other);
            ch.bond(k, 3 * (0.5 + ch.trait("friendliness")), System.currentTimeMillis());
            if (other instanceof AiPlayerEntity a) {
                CharacterProfile oc = SmpManager.get().character(a.characterId());
                if (oc != null) oc.bond(ch.id, 3 * (0.5 + oc.trait("friendliness")), System.currentTimeMillis());
            }
            say(l, smallTalk(l, other));
            ch.memory.conversations.add(name(other) + ": " + status());
            while (ch.memory.conversations.size() > 30) ch.memory.conversations.remove(0);
            return Status.DONE;
        }
        String describe() { return "talking to " + name(other); }
    }

    /** Small talk grounded in the character's real state and relationship, never invented events. */
    private String smallTalk(ServerLevel l, LivingEntity other) {
        String n = name(other);
        CharacterProfile.Relationship r = ch.relation(keyOf(other));
        List<String> lines = new ArrayList<>();
        if (r.type.equals("best_friend")) lines.add("Good to see you, " + n + ". Glad we're on the same team.");
        if (r.type.equals("rival")) lines.add(n + ", I'm still ahead of you, you know.");
        if (ch.home != null) lines.add("My shelter's at " + ch.home[0] + ", " + ch.home[2] + " if you need a place to stay, " + n + ".");
        if (woodUnits() > 16) lines.add("I have plenty of wood if anyone needs some.");
        if (self.food < 10) lines.add("I'm getting hungry, " + n + ". Seen any animals?");
        if (stonePick()) lines.add("Got myself a stone pickaxe. Mining is going well.");
        if (ch.memory.locations.containsKey("trees") && lines.size() < 2) { int[] t = ch.memory.locations.get("trees"); lines.add("There are trees near " + t[0] + ", " + t[2] + "."); }
        if (ch.trait("humor") > 0.6) lines.add("If a creeper shows up, I'm blaming you, " + n + ".");
        if (lines.isEmpty()) lines.add("Hey " + n + ", I'm " + status() + ".");
        return lines.get(l.getRandom().nextInt(lines.size()));
    }

    /** Builds a 5x5 cabin (2-high walls with a doorway, flat roof) from blocks the AI owns: about 55 blocks. */
    final class Shelter extends Job {
        static final int BLOCKS = 55;
        final List<BlockPos> plan = new ArrayList<>(); BlockPos origin; int idx; Walker walk; int placeCd;
        Shelter() { super("build", "cabin_5x5"); working = true; timeout = 20 * 240; }
        Status tick(ServerLevel l) {
            if (origin == null) {
                origin = site(l);
                if (origin == null) { reason = "no flat ground nearby"; return Status.FAILED; }
                for (int y = 0; y < 2; y++) for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) {
                    boolean edge = x == 0 || x == 4 || z == 0 || z == 4;
                    boolean door = z == 0 && x == 2;
                    if (edge && !door) plan.add(origin.offset(x, y, z));
                }
                for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) plan.add(origin.offset(x, 2, z));
                say(l, "Starting my shelter at " + origin.getX() + ", " + origin.getZ() + ".");
            }
            while (idx < plan.size() && l.getBlockState(plan.get(idx)).isSolidRender()) idx++;
            if (idx >= plan.size()) {
                ch.home = new int[]{origin.getX() + 2, origin.getY(), origin.getZ() + 2};
                MarvelServer.get().history("build", ch.displayName() + " built a shelter at " + ch.home[0] + " " + ch.home[1] + " " + ch.home[2], List.of(ch.id));
                say(l, "My shelter is finished!");
                return Status.DONE;
            }
            BlockPos p = plan.get(idx);
            if (self.distanceToSqr(Vec3.atCenterOf(p)) > 20) {
                if (walk == null || !walk.target.equals(p)) walk = new Walker(p.below(p.getY() - origin.getY()), 3.5);
                if (walk.step(l) == Status.FAILED) { idx++; walk = null; }
                return Status.RUNNING;
            }
            if (placeCd-- > 0) return Status.RUNNING;
            placeCd = 3;
            if (!l.getBlockState(p).canBeReplaced()) { idx++; return Status.RUNNING; }
            if (self.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(p))) { self.getNavigation().moveTo(origin.getX() + 2.5, origin.getY(), origin.getZ() - 1.5, 1.2); return Status.RUNNING; }
            BlockState block = takeBuildBlock();
            if (block == null) { reason = "ran out of blocks"; return Status.FAILED; }
            l.setBlock(p, block, 3);
            block.getSounds(l).placeSound().ifPresent(h -> l.playSound(null, p, h.value(), net.minecraft.sounds.SoundSource.BLOCKS, 1f, 1f));
            self.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
            ch.stats.blocksPlaced++;
            idx++;
            return Status.RUNNING;
        }
        private BlockState takeBuildBlock() {
            if (self.count(s -> s.is(ItemTags.PLANKS)) == 0) logsToPlanks(4);
            for (int i = 0; i < self.inventory.getContainerSize(); i++) {
                ItemStack s = self.inventory.getItem(i);
                if (s.is(ItemTags.PLANKS) || s.is(Items.COBBLESTONE) || s.is(Items.COBBLED_DEEPSLATE) || s.is(Items.DIRT)) {
                    Block b = Block.byItem(s.getItem());
                    self.inventory.removeItem(i, 1);
                    return b.defaultBlockState();
                }
            }
            return null;
        }
        private BlockPos site(ServerLevel l) {
            BlockPos c = self.blockPosition();
            for (int tries = 0; tries < 30; tries++) {
                BlockPos o = c.offset(l.getRandom().nextInt(17) - 8, 0, l.getRandom().nextInt(17) - 8);
                o = l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, o);
                boolean ok = true;
                for (int x = 0; x < 5 && ok; x++) for (int z = 0; z < 5 && ok; z++) {
                    BlockPos g = o.offset(x, -1, z);
                    if (!l.getBlockState(g).isSolidRender() || !l.getFluidState(g.above()).isEmpty()) ok = false;
                    for (int y = 0; y < 3 && ok; y++) if (!l.getBlockState(o.offset(x, y, z)).canBeReplaced()) ok = false;
                }
                if (ok) return o;
            }
            return null;
        }
        String describe() { return "building a shelter (" + Math.min(idx, plan.size()) + "/" + Math.max(BLOCKS, plan.size()) + ")"; }
    }

    // ------------------------------------------------------------------ progression: iron, diamonds, armor

    static final String[] IRON_ORDER = {"iron_pickaxe", "iron_sword", "iron_chestplate", "iron_leggings", "iron_helmet", "iron_boots"};
    static final String[] DIAMOND_ORDER = {"diamond_pickaxe", "diamond_sword", "diamond_chestplate", "diamond_leggings", "diamond_helmet", "diamond_boots"};

    static int tier(ItemStack s) {
        if (s.isEmpty()) return 0;
        String id = BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
        return id.startsWith("netherite") ? 5 : id.startsWith("diamond") ? 4 : id.startsWith("iron") ? 3 : id.startsWith("stone") || id.startsWith("chainmail") || id.startsWith("copper") ? 2 : 1;
    }
    private static String part(String id) { int i = id.lastIndexOf('_'); return i < 0 ? id : id.substring(i); }

    /** True if the character holds or wears this item or a better one of the same kind. */
    boolean owns(String id) {
        int want = tier(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(id))));
        String kind = part(id);
        java.util.function.Predicate<ItemStack> ok = s -> !s.isEmpty() && part(BuiltInRegistries.ITEM.getKey(s.getItem()).getPath()).equals(kind) && tier(s) >= want;
        for (EquipmentSlot e : EquipmentSlot.values()) if (ok.test(self.getItemBySlot(e))) return true;
        return self.count(ok) > 0;
    }
    String nextGear(String[] order) { for (String id : order) if (!owns(id)) return id; return null; }
    int nextIronNeed() { String n = nextGear(IRON_ORDER); return n == null ? 0 : RECIPES.get(n).iron(); }
    int nextDiamondNeed() { String n = nextGear(DIAMOND_ORDER); return n == null ? 0 : RECIPES.get(n).diamond(); }
    String bestPickaxe() { return owns("diamond_pickaxe") ? "diamond" : owns("iron_pickaxe") ? "iron" : owns("stone_pickaxe") ? "stone" : owns("wooden_pickaxe") ? "wooden" : "none"; }
    double fuelItems() { return self.count(s -> s.is(ItemTags.COALS)) * 8 + (self.count(s -> s.is(ItemTags.PLANKS)) + self.count(s -> s.is(ItemTags.LOGS))) * 1.5; }

    private void progressionGoals(Map<String, Double> score) {
        double amb = ch.trait("ambition");
        String iron = nextGear(IRON_ORDER);
        int ingots = self.count(s -> s.is(Items.IRON_INGOT)), raw = self.count(s -> s.is(Items.RAW_IRON));
        if (iron != null) {
            int need = RECIPES.get(iron).iron();
            double w = 38 * (0.6 + amb);
            if (ingots >= need) score.put("craft_gear:" + iron, w + 8);
            else if (ingots + raw >= need) score.put(fuelItems() >= raw ? "smelt" : "wood", w + 5);
            else score.put("mine_iron", w);
        }
        if (ironPick() && owns("iron_sword")) {
            String dia = nextGear(DIAMOND_ORDER);
            if (dia != null) {
                int need = RECIPES.get(dia).diamond(), have = self.count(s -> s.is(Items.DIAMOND));
                double w = 34 * (0.6 + amb + 0.3 * ch.trait("courage"));
                if (have >= need) score.put("craft_gear:" + dia, w + 10);
                else if (self.count(s -> s.has(net.minecraft.core.component.DataComponents.FOOD)) >= 2) score.put("mine_diamond", w);
                else score.merge("food", 40.0, Math::max); // stock up on food before a long trip underground
            }
        }
    }

    /** Wears the best armor it carries (real armor slots: it changes the damage it takes). */
    void equipArmor(ServerLevel l) {
        for (int i = 0; i < self.inventory.getContainerSize(); i++) {
            ItemStack st = self.inventory.getItem(i);
            var eq = st.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
            if (eq == null || eq.slot().getType() != EquipmentSlot.Type.HUMANOID_ARMOR) continue;
            ItemStack cur = self.getItemBySlot(eq.slot());
            if (tier(st) <= tier(cur)) continue;
            ItemStack piece = self.inventory.removeItemNoUpdate(i);
            self.setItemSlot(eq.slot(), piece);
            if (!cur.isEmpty()) self.inventory.setItem(i, cur);
            self.playSound(SoundEvents.ARMOR_EQUIP_IRON.value(), 0.8f, 1f);
            if (tier(piece) >= 4 && l.getRandom().nextFloat() < 0.7) say(l, "Diamond armor. Now we're talking.");
        }
    }

    /** Digs out of gravel/sand that fell on it (as a player would, with a shovel swing per block). */
    void unbury(ServerLevel l) {
        for (BlockPos p : List.of(BlockPos.containing(self.getEyePosition()), self.blockPosition())) {
            BlockState s = l.getBlockState(p);
            if (s.isAir() || !s.getFluidState().isEmpty()) continue;
            float hard = s.getDestroySpeed(l, p);
            if (s.getBlock() instanceof net.minecraft.world.level.block.FallingBlock || hard >= 0 && hard <= 0.6f) {
                self.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
                l.destroyBlock(p, true, self);
                ch.stats.blocksMined++;
                return;
            }
        }
    }

    /** Mines real ore it can see (exposed to air), digs a safe staircase down and branch tunnels when none is visible. */
    final class MineOre extends Job {
        final String kind; final int want; final Predicate<BlockState> ore; final int targetY; final Item drop; final int start;
        Walker walk, relocate; Breaker brk; BlockPos target; int collect, searchCd, moveTicks, straight, turns, relocations;
        final List<BlockPos> dig = new ArrayList<>(); BlockPos moveTo; Direction dir;
        MineOre(String kind, int want) {
            super(kind.equals("diamond") ? "diamond" : kind, "visible_ore");
            this.kind = kind; this.want = want; working = true;
            switch (kind) {
                case "diamond" -> { ore = s -> s.is(Blocks.DIAMOND_ORE) || s.is(Blocks.DEEPSLATE_DIAMOND_ORE); targetY = -57; drop = Items.DIAMOND; timeout = 20 * 60 * 20; }
                case "coal" -> { ore = s -> s.is(Blocks.COAL_ORE) || s.is(Blocks.DEEPSLATE_COAL_ORE); targetY = 40; drop = Items.COAL; timeout = 20 * 60 * 6; }
                default -> { ore = s -> s.is(BlockTags.IRON_ORES); targetY = 14; drop = Items.RAW_IRON; timeout = 20 * 60 * 10; }
            }
            start = self.count(s -> s.is(drop));
        }
        int got() { return self.count(s -> s.is(drop)) - start; }
        Status tick(ServerLevel l) {
            if (got() >= want) return Status.DONE;
            if (self.food <= 6 && self.count(s -> s.has(net.minecraft.core.component.DataComponents.FOOD)) == 0) { reason = "too hungry to keep mining"; return Status.FAILED; }
            if (relocate != null) {
                Status r = relocate.step(l);
                if (r == Status.RUNNING) return Status.RUNNING;
                relocate = null; turns = 0; dig.clear(); moveTo = null; brk = null;
                dir = Direction.Plane.HORIZONTAL.getRandomDirection(l.getRandom());
            }
            if (turns > 4) {
                // every direction is blocked here (water above, lava, bedrock): walk to fresh ground and dig again
                if (++relocations > 4) { reason = "blocked in every direction"; return Status.FAILED; }
                BlockPos f = self.blockPosition();
                int dx = (l.getRandom().nextBoolean() ? 1 : -1) * (10 + l.getRandom().nextInt(10));
                int dz = (l.getRandom().nextBoolean() ? 1 : -1) * (10 + l.getRandom().nextInt(10));
                BlockPos to = l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, f.offset(dx, 0, dz));
                if (f.getY() < to.getY() - 6) to = f.offset(dx / 2, 0, dz / 2); // underground: try a nearby spot at the same depth
                relocate = new Walker(to, 2.5); strategy = "relocate";
                return Status.RUNNING;
            }
            if (collect > 0) { collect--; return Status.RUNNING; }
            if (target == null && dig.isEmpty() && moveTo == null && --searchCd <= 0) {
                searchCd = 20;
                BlockPos p = findBlock(l, 10, 6, ore);
                if (p != null) { target = p; walk = new Walker(p, 3.2); brk = null; strategy = "visible_ore"; }
            }
            if (target != null) {
                if (brk == null) {
                    Status w = walk.step(l);
                    if (w == Status.FAILED) { blacklist.add(target); target = null; return Status.RUNNING; }
                    if (w == Status.DONE) brk = new Breaker(target);
                    return Status.RUNNING;
                }
                Status b = brk.step(l);
                if (b == Status.FAILED) { blacklist.add(target); target = null; brk = null; return Status.RUNNING; }
                if (b == Status.DONE) {
                    BlockPos was = target; target = null; brk = null; collect = 15;
                    self.getNavigation().moveTo(was.getX() + .5, was.getY(), was.getZ() + .5, 1.1);
                    if (kind.equals("diamond") && got() == 0 && l.getRandom().nextFloat() < 0.8) say(l, "DIAMONDS!");
                }
                return Status.RUNNING;
            }
            return digStep(l);
        }

        private Status digStep(ServerLevel l) {
            if (dir == null) dir = self.getDirection();
            if (!dig.isEmpty()) {
                BlockPos q = dig.get(0);
                if (brk == null) {
                    BlockState s = l.getBlockState(q);
                    if (s.isAir() || s.canBeReplaced() && s.getFluidState().isEmpty()) { dig.remove(0); return Status.RUNNING; }
                    if (s.getDestroySpeed(l, q) < 0 || !s.getFluidState().isEmpty()) { dig.clear(); moveTo = null; turn(); return Status.RUNNING; }
                    brk = new Breaker(q);
                }
                Status b = brk.step(l);
                if (b != Status.RUNNING) {
                    brk = null;
                    if (b == Status.FAILED) { dig.clear(); moveTo = null; turn(); }
                    // falling gravel/sand refills the spot: it is broken again on the next pass
                }
                return Status.RUNNING;
            }
            if (moveTo != null) {
                if (self.position().distanceToSqr(Vec3.atBottomCenterOf(moveTo)) < 0.36) { moveTo = null; turns = 0; return Status.RUNNING; }
                if (++moveTicks > 80) { moveTo = null; turn(); return Status.RUNNING; }
                if (moveTicks % 10 == 1) self.getNavigation().moveTo(moveTo.getX() + .5, moveTo.getY(), moveTo.getZ() + .5, 1.0);
                if (self.getNavigation().isDone()) self.getMoveControl().setWantedPosition(moveTo.getX() + .5, moveTo.getY(), moveTo.getZ() + .5, 0.8);
                return Status.RUNNING;
            }
            BlockPos feet = self.blockPosition();
            boolean down = feet.getY() > targetY;
            strategy = down ? "staircase" : "branch_tunnel";
            BlockPos next = down ? feet.relative(dir).below() : feet.relative(dir);
            if (!safe(l, next, down)) { turn(); return Status.RUNNING; }
            BlockPos floor = next.below();
            if (!l.getBlockState(floor).isSolidRender()) {
                if (l.getFluidState(floor).is(FluidTags.LAVA) || !placeBlock(l, floor)) { turn(); return Status.RUNNING; }
            }
            if (down) { dig.add(next.above(2)); }
            dig.add(next.above()); dig.add(next);
            moveTo = next; moveTicks = 0;
            if (!down && ++straight >= 24) { straight = 0; dir = l.getRandom().nextBoolean() ? dir.getClockWise() : dir.getCounterClockWise(); }
            return Status.RUNNING;
        }

        private void turn() { dir = dir.getClockWise(); turns++; }

        /** Never digs into or next to lava; never digs where water would pour in from above. */
        private boolean safe(ServerLevel l, BlockPos next, boolean down) {
            List<BlockPos> cells = down ? List.of(next, next.above(), next.above(2)) : List.of(next, next.above());
            for (BlockPos c : cells) {
                for (Direction d : Direction.values()) if (l.getFluidState(c.relative(d)).is(FluidTags.LAVA)) return false;
                if (l.getFluidState(c).is(FluidTags.LAVA)) return false;
            }
            return !l.getFluidState(next.above(down ? 3 : 2)).is(FluidTags.WATER);
        }

        String describe() {
            String what = kind.equals("diamond") ? "diamonds" : kind.equals("coal") ? "coal" : "iron ore";
            String how = relocate != null ? "moving to fresh ground" : target != null ? "mining a visible vein" : self.blockPosition().getY() > targetY ? "digging down (y " + self.blockPosition().getY() + ")" : "branch mining at y " + self.blockPosition().getY();
            return "mining " + what + " (" + got() + "/" + want + ", " + how + ")";
        }
    }

    /** Places a block it carries (cobblestone, deepslate or dirt), e.g. to bridge a gap. */
    boolean placeBlock(ServerLevel l, BlockPos at) {
        for (Item it : List.of(Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.DIRT)) {
            if (self.count(s -> s.is(it)) == 0) continue;
            self.remove(s -> s.is(it), 1);
            l.setBlock(at, ((net.minecraft.world.item.BlockItem) it).getBlock().defaultBlockState(), 3);
            ch.stats.blocksPlaced++;
            return true;
        }
        return false;
    }

    /** Smelts raw iron in a real furnace block, at the furnace's real speed (10 s per item). */
    final class Smelt extends Job {
        final int want; BlockPos furnace; int loaded, taken;
        Smelt(int want) { super("smelt", "furnace"); this.want = want; timeout = 20 * (30 + want * 12); working = true; }
        Status tick(ServerLevel l) {
            if (furnace == null) {
                for (BlockPos p : BlockPos.betweenClosed(self.blockPosition().offset(-6, -2, -6), self.blockPosition().offset(6, 2, 6)))
                    if (l.getBlockEntity(p) instanceof AbstractFurnaceBlockEntity f && l.getBlockState(p).is(Blocks.FURNACE)
                            && (f.getItem(0).isEmpty() || f.getItem(0).is(Items.RAW_IRON)) && (f.getItem(2).isEmpty() || f.getItem(2).is(Items.IRON_INGOT))) { furnace = p.immutable(); break; }
                if (furnace == null) {
                    if (!has(Items.FURNACE)) { String e = craft(l, "furnace"); if (e != null) { reason = "furnace: " + e; return Status.FAILED; } }
                    BlockPos at = placeSpot(l);
                    if (at == null) { reason = "no room for a furnace"; return Status.FAILED; }
                    self.remove(s -> s.is(Items.FURNACE), 1);
                    l.setBlock(at, Blocks.FURNACE.defaultBlockState(), 3);
                    ch.stats.blocksPlaced++;
                    furnace = at;
                }
            }
            if (!(l.getBlockEntity(furnace) instanceof AbstractFurnaceBlockEntity f)) { reason = "the furnace is gone"; return Status.FAILED; }
            Vec3 fc = Vec3.atCenterOf(furnace);
            self.getLookControl().setLookAt(fc);
            if (self.distanceToSqr(fc) > 12 && ticks % 20 == 0) self.getNavigation().moveTo(fc.x, fc.y, fc.z, 1.0);
            if (loaded == 0) {
                int n = Math.min(want, self.count(s -> s.is(Items.RAW_IRON)));
                if (n == 0) { reason = "no raw iron"; return Status.FAILED; }
                if (f.getItem(1).isEmpty()) {
                    ItemStack fuel = takeFuel(n);
                    if (fuel == null) { reason = "no fuel"; return Status.FAILED; }
                    f.setItem(1, fuel);
                }
                ItemStack in = f.getItem(0);
                self.remove(s -> s.is(Items.RAW_IRON), n);
                f.setItem(0, in.isEmpty() ? new ItemStack(Items.RAW_IRON, n) : in.copyWithCount(in.getCount() + n));
                f.setChanged();
                loaded = n;
                if (l.getRandom().nextFloat() < 0.5) say(l, "Smelting " + n + " iron. Ten seconds each, no shortcuts.");
            }
            ItemStack out = f.getItem(2);
            if (!out.isEmpty()) {
                ItemStack got = f.removeItemNoUpdate(2);
                f.setChanged();
                taken += got.getCount();
                self.xp += got.getCount();
                ItemStack rest = self.inventory.addItem(got);
                if (!rest.isEmpty()) self.spawnAtLocation(l, rest);
            }
            if (taken >= loaded) return Status.DONE;
            if (ticks > 60 && f.getItem(0).isEmpty() && f.getItem(2).isEmpty() && !l.getBlockState(furnace).getValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT)) return taken > 0 ? Status.DONE : fail("the furnace went out");
            return Status.RUNNING;
        }
        private Status fail(String r) { reason = r; return Status.FAILED; }
        /** Coal smelts 8 items, planks and logs 1.5 each (vanilla burn times). */
        private ItemStack takeFuel(int items) {
            int coal = self.count(s -> s.is(ItemTags.COALS));
            if (coal > 0) { int n = Math.min(coal, (items + 7) / 8); Item it = firstItem(s -> s.is(ItemTags.COALS)); self.remove(s -> s.is(it), n); return new ItemStack(it, n); }
            int need = (int) Math.ceil(items / 1.5);
            for (var tag : List.of(ItemTags.PLANKS, ItemTags.LOGS)) {
                Item it = firstItem(s -> s.is(tag));
                if (it == null) continue;
                int n = Math.min(need, self.count(s -> s.is(it)));
                self.remove(s -> s.is(it), n);
                return new ItemStack(it, n);
            }
            return null;
        }
        String describe() { return "smelting iron (" + taken + "/" + Math.max(loaded, want) + ")"; }
    }

    Item firstItem(Predicate<ItemStack> p) {
        for (int i = 0; i < self.inventory.getContainerSize(); i++) { ItemStack s = self.inventory.getItem(i); if (!s.isEmpty() && p.test(s)) return s.getItem(); }
        return null;
    }

    // ------------------------------------------------------------------ superhero or villain

    static final List<String> HERO_PATH = List.of("durability", "super_strength", "regeneration", "energy_shield", "repulsor", "super_speed", "lightning", "unibeam");
    static final List<String> VILLAIN_PATH = List.of("super_strength", "life_drain", "durability", "fire", "chaos_magic", "regeneration", "invisibility", "reality_pulse");
    private static final Set<Item> SACRIFICE_OK = Set.of(Items.DIAMOND, Items.EMERALD, Items.GOLD_INGOT, Items.IRON_INGOT, Items.LAPIS_LAZULI,
            Items.REDSTONE, Items.COAL, Items.COPPER_INGOT, Items.RAW_GOLD, Items.RAW_COPPER, Items.QUARTZ, Items.AMETHYST_SHARD);

    boolean isHero() { return ch.pathChosen && "hero".equals(ch.alignment); }

    /** How many of an item the character still needs for its own gear (never sacrificed). */
    private int keep(Item it) {
        if (it == Items.DIAMOND) { int n = 0; for (String id : DIAMOND_ORDER) if (!owns(id)) n += RECIPES.get(id).diamond(); return n; }
        if (it == Items.IRON_INGOT) { int n = 4; for (String id : IRON_ORDER) if (!owns(id)) n += RECIPES.get(id).iron(); return n; }
        if (it == Items.COAL) return 16;
        return 0;
    }

    /**
     * The AI earns Power Cores with the same rules as players: the XP Reactor (100 XP = 5 cores) and the
     * Sacrifice Chamber for surplus valuables it mined itself. Then it declares a path and unlocks powers on it.
     */
    private void ascend(ServerLevel l) {
        MarvelServer ms = MarvelServer.get();
        PowerProfile p = ms.profileOf(self);
        if (p == null || ms.progression() == null) return;
        long t = l.getGameTime();
        if (self.xp >= 100) {
            int units = self.xp / 100;
            self.xp -= units * 100;
            p.earn(t, "xp " + units * 100 + " XP", units * 5 * p.multiplier());
        }
        for (int i = 0; i < self.inventory.getContainerSize(); i++) {
            ItemStack st = self.inventory.getItem(i);
            if (st.isEmpty() || !SACRIFICE_OK.contains(st.getItem())) continue;
            Item it = st.getItem();
            int surplus = self.count(s -> s.is(it)) - keep(it);
            if (surplus <= 0) continue;
            int n = Math.min(surplus, st.getCount());
            double cores = ms.progression().valueOf(st) * n * p.multiplier();
            if (cores < 0.01) continue;
            self.inventory.removeItem(i, n);
            p.earn(t, "sacrifice " + n + "x " + BuiltInRegistries.ITEM.getKey(it).getPath(), cores);
            Fx.burst(l, ParticleTypes.END_ROD, self.position().add(0, 1, 0), 20, 0.4, 0.05);
            if (cores >= 1) ms.history("sacrifice", ch.displayName() + " sacrificed " + n + " " + st.getHoverName().getString() + " for " + String.format("%.2f", cores) + " Power Cores", List.of(ch.id));
        }
        if (!ch.pathChosen && (p.cores >= 3 || owns("diamond_pickaxe"))) choosePath(l);
        if (!ch.pathChosen) return;
        for (String id : "villain".equals(ch.alignment) ? VILLAIN_PATH : HERO_PATH) {
            if (p.unlocked.contains(id)) continue;
            var d = com.zmf.ai.marvel.MarvelData.get().power(id);
            if (d == null || !"implemented".equals(PowerEngine.STATUS.get(id))) continue;
            if (p.cores + 1e-9 < d.cost()) break; // saving up for the next power on the path
            if (ms.engine().unlock(p, id, t) != null) break;
            if (!d.active()) ms.engine().setEnabled(self, p, id, true);
            say(l, ("villain".equals(ch.alignment) ? "Feel that? " : "New power: ") + d.name() + ".");
            ms.history("unlock", ch.displayName() + " unlocked " + d.name(), List.of(ch.id));
            Fx.spiral(l, ParticleTypes.TOTEM_OF_UNDYING, self.position(), 0.8, 2.2, 3, 60, 0);
            Fx.sound(l, self.position(), SoundEvents.BEACON_POWER_SELECT, 1f, 1.2f);
            break;
        }
    }

    /** Heroes stay heroes and villains stay villains; neutral characters choose from their own traits. */
    private void choosePath(ServerLevel l) {
        if (!"hero".equals(ch.alignment) && !"villain".equals(ch.alignment)) {
            double v = ch.trait("competitiveness") + ch.trait("ambition") + ch.trait("independence")
                    - ch.trait("friendliness") - ch.trait("cooperation") - ch.trait("loyalty");
            ch.alignment = v > 0.4 ? "villain" : "hero";
        }
        ch.pathChosen = true;
        boolean villain = "villain".equals(ch.alignment);
        say(l, villain ? "I'm done playing nice. From now on, I take what I want." : "With power comes responsibility. I'll protect this world.");
        MarvelServer.get().history("ascension", ch.displayName() + " became a " + (villain ? "super villain" : "superhero"), List.of(ch.id));
        Vec3 at = self.position();
        Fx.burst(l, villain ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.END_ROD, at.add(0, 1, 0), 120, 0.8, 0.2);
        for (int i = 0; i < 4; i++) Fx.ring(l, villain ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.FLAME, at.add(0, 0.2 + i * 0.6, 0), 1.2 + i * 0.4, 32);
        if (villain) Fx.sound(l, at, SoundEvents.WITHER_SPAWN, 0.8f, 1f); else Fx.sound(l, at, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1f);
    }

    private LivingEntity duelTarget(ServerLevel l) {
        AiPlayerEntity best = null;
        for (AiPlayerEntity a : l.getEntitiesOfClass(AiPlayerEntity.class, self.getBoundingBox().inflate(24), a -> a != self && a.isAlive() && a.getHealth() >= 14)) {
            CharacterProfile o = SmpManager.get().character(a.characterId());
            if (o != null && "hero".equals(o.alignment) && (best == null || a.distanceTo(self) < best.distanceTo(self))) best = a;
        }
        return best;
    }
}

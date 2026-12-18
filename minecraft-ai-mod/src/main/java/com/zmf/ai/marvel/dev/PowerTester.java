package com.zmf.ai.marvel.dev;

import com.zmf.ai.marvel.MarvelData;
import com.zmf.ai.marvel.MarvelServer;
import com.zmf.ai.marvel.power.Fx;
import com.zmf.ai.marvel.power.PowerEngine;
import com.zmf.ai.marvel.power.PowerProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Developer test: activates each of the 30 powers on the server for real and measures the result
 * in game terms (health lost by a target, attributes, abilities, effects, position). Only runs in
 * the -Dzmf.autotest harness. Results are what happened, never assumed.
 */
public final class PowerTester {
    public static final Map<String, String> RESULTS = new LinkedHashMap<>();
    public static volatile boolean done;
    public static volatile long fxScaleLow = -1, fxScaleHigh = -1;

    private final ServerPlayer p;
    private final ServerLevel l;
    private final PowerProfile prof;
    private final PowerEngine eng;
    private final List<Case> cases = new ArrayList<>();
    private int idx = -1;
    private Zombie target;
    private Vec3 base;
    private double before;
    private long fxBefore;
    private int actBefore;
    private Vec3 tBefore;

    record Case(String id, int delay, Function<PowerTester, String> verify) {}

    public PowerTester(ServerPlayer p) {
        this.p = p;
        this.l = (ServerLevel) p.level();
        MarvelServer ms = MarvelServer.get();
        this.prof = ms.profileOf(p);
        this.eng = ms.engine();
        for (String id : List.of("repulsor", "fire", "ice", "water", "chaos_magic", "unibeam", "energy_pulse", "lightning", "life_drain"))
            cases.add(new Case(id, 45, t -> t.damaged()));
        // Reality Pulse is a crowd-control power (no damage by design): verify the debuffs really landed.
        cases.add(new Case("reality_pulse", 15, t -> t.target.hasEffect(MobEffects.GLOWING) && t.target.hasEffect(MobEffects.WEAKNESS)
                ? "target glowing and weakened, levitation " + t.target.hasEffect(MobEffects.LEVITATION) : "FAIL: no debuff on target"));
        cases.add(new Case("wind", 25, t -> t.moved(1.5)));
        cases.add(new Case("telekinesis", 15, t -> t.lifted()));
        cases.add(new Case("teleport", 10, t -> t.p.position().distanceTo(t.base) > 2.5 ? "moved " + f(t.p.position().distanceTo(t.base)) + " blocks" : "FAIL: did not move"));
        cases.add(new Case("super_strength", 25, t -> attr(t, Attributes.ATTACK_DAMAGE, 4.5)));
        cases.add(new Case("super_speed", 25, t -> attr(t, Attributes.MOVEMENT_SPEED, 0.15)));
        cases.add(new Case("super_jump", 25, t -> attr(t, Attributes.JUMP_STRENGTH, 0.8)));
        cases.add(new Case("gamma", 25, t -> { String a = attr(t, Attributes.SCALE, 1.5); return a.startsWith("FAIL") ? a : a + ", max health " + f(t.p.getMaxHealth()); }));
        cases.add(new Case("durability", 25, t -> t.reduces(8)));
        cases.add(new Case("energy_shield", 25, t -> t.reduces(10)));
        cases.add(new Case("mystic_shield", 25, t -> t.reduces(10)));
        cases.add(new Case("immortality", 25, t -> { float h = t.p.getHealth(); t.p.hurtServer(t.l, t.l.damageSources().mobAttack(t.target), 30); return t.p.getHealth() >= h && t.p.isAlive() ? "30 damage blocked" : "FAIL: lost " + f(h - t.p.getHealth()); }));
        cases.add(new Case("energy_absorption", 25, t -> { t.prof.energy = 10; float h = t.p.getHealth(); t.p.hurtServer(t.l, t.l.damageSources().onFire(), 4); return t.p.getHealth() >= h && t.prof.energy > 10 ? "fire absorbed, energy " + f(t.prof.energy) : "FAIL: health " + f(h) + "->" + f(t.p.getHealth()) + " energy " + f(t.prof.energy); }));
        cases.add(new Case("regeneration", 70, t -> t.p.getHealth() > 10.5 ? "health 10 -> " + f(t.p.getHealth()) + " in 3.5s with food below the natural-regen level" : "FAIL: health " + f(t.p.getHealth())));
        cases.add(new Case("water_breathing", 45, t -> t.p.hasEffect(MobEffects.WATER_BREATHING) ? "water breathing effect active" : "FAIL: no effect"));
        cases.add(new Case("invisibility", 45, t -> t.p.hasEffect(MobEffects.INVISIBILITY) && t.p.isInvisible() ? "player invisible" : "FAIL: visible"));
        for (String f : List.of("flight", "cosmic_flight", "magic_flight"))
            cases.add(new Case(f, 25, t -> t.p.getAbilities().mayfly ? "may fly, flying speed " + t.p.getAbilities().getFlyingSpeed() : "FAIL: mayfly false"));
        cases.add(new Case("water_walking", 10, t -> t.prof.enabled.contains("water_walking") ? "enabled (movement is applied by the client; checked by the client harness)" : "FAIL: not enabled"));
        cases.add(new Case("power_fusion", 25, t -> t.fusion()));
    }

    public void start() {
        RESULTS.clear();
        done = false;
        // Test setup (documented in the report): God Emperor sandbox with costs/energy/cooldowns off
        // so every power can be exercised, but damage immunity and free flight OFF so they do not
        // mask what each power does. The inventory is emptied to prove no vanilla items are used.
        prof.godNoDamage = false;
        prof.godFreeFlight = false;
        prof.godNoLimits = false;
        p.getInventory().clearContent();
        eng.applyFlight(p, prof);
        next();
    }

    private void next() {
        for (String on : List.copyOf(prof.enabled)) eng.setEnabled(p, prof, on, false);
        if (target != null) target.discard();
        target = null;
        p.setHealth(p.getMaxHealth());
        idx++;
        if (idx >= cases.size()) { measureFxScale(); return; }
        Case c = cases.get(idx);
        try { setup(c); } catch (RuntimeException e) { RESULTS.put(c.id(), "FAIL: setup error " + e); next(); return; }
        MarvelServer.get().later(l, c.delay(), () -> {
            String r;
            try { r = c.verify().apply(this); } catch (RuntimeException e) { r = "FAIL: " + e; }
            int acts = eng.activations.getOrDefault(c.id(), 0) - actBefore;
            long fx = Fx.emitted - fxBefore;
            if (!r.startsWith("FAIL") && fx <= 0 && !c.id().equals("water_walking")) r = "FAIL: no visual effect emitted (" + r + ")";
            RESULTS.put(c.id(), (r.startsWith("FAIL") ? "" : "PASS: ") + r + " | activations +" + acts + ", particles +" + fx + " | status " + PowerEngine.STATUS.getOrDefault(c.id(), "unavailable"));
            System.out.println("[ZMF-AUTOTEST] power " + c.id() + " -> " + RESULTS.get(c.id()));
            next();
        });
    }

    private void setup(Case c) {
        // Face south (+Z) on flat ground; a slowed zombie stands 5 blocks ahead.
        base = p.position();
        p.teleportTo(l, base.x, base.y, base.z, java.util.Set.of(), 0f, 0f, true);
        p.getFoodData().setFoodLevel(17);
        p.getFoodData().setSaturation(0);
        target = EntityTypes.ZOMBIE.create(l, EntitySpawnReason.TRIGGERED);
        BlockPos tp = l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, BlockPos.containing(base.add(0, 0, 5)));
        target.snapTo(tp.getX() + 0.5, tp.getY(), tp.getZ() + 0.5, 180f, 0f);
        target.setPersistenceRequired();
        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 20 * 60, 10, false, false, false));
        target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 20 * 60, 10, false, false, false));
        target.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 20 * 60, 0, false, false, false)); // daylight must not burn it
        l.addFreshEntity(target);
        p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        tBefore = target.position();
        before = target.getHealth();
        fxBefore = Fx.emitted;
        actBefore = eng.activations.getOrDefault(c.id(), 0);
        var d = MarvelData.get().power(c.id());
        if (c.id().equals("regeneration")) p.setHealth(10);
        if (c.id().equals("life_drain")) p.setHealth(10);
        String err;
        if (c.id().equals("power_fusion")) {
            prof.loadout = new ArrayList<>(List.of("repulsor", "flight", "cosmic_flight", "super_strength"));
            err = eng.fusion(p, prof);
        } else if (d.active()) err = eng.cast(p, prof, c.id());
        else err = eng.setEnabled(p, prof, c.id(), true);
        if (err != null) throw new IllegalStateException(err);
    }

    private String damaged() {
        double lost = target.isAlive() ? before - target.getHealth() : before;
        String id = cases.get(idx).id();
        String extra = id.equals("life_drain") ? ", caster healed to " + f(p.getHealth()) : "";
        if (id.equals("life_drain") && p.getHealth() <= 10) return "FAIL: target lost " + f(lost) + " but caster was not healed";
        return lost > 0 ? "target lost " + f(lost) + " health" + (target.isAlive() ? "" : " (killed)") + extra : "FAIL: target unharmed";
    }

    private String moved(double min) {
        double d = target.position().distanceTo(tBefore);
        return d >= min || target.getHealth() < before ? "target pushed " + f(d) + " blocks" : "FAIL: target moved only " + f(d);
    }

    private String lifted() {
        double dy = target.getY() - tBefore.y;
        return dy > 0.8 ? "target lifted " + f(dy) + " blocks" : "FAIL: lifted " + f(dy);
    }

    private String reduces(float dmg) {
        float h = p.getHealth();
        p.hurtServer(l, l.damageSources().mobAttack(target), dmg);
        float lost = h - p.getHealth();
        return lost < dmg - 0.01 ? dmg + " damage reduced to " + f(lost) : "FAIL: took " + f(lost) + " of " + dmg;
    }

    private static String attr(PowerTester t, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> a, double min) {
        double v = t.p.getAttributeValue(a);
        return v >= min ? a.unwrapKey().map(k -> k.identifier().getPath()).orElse("attribute") + " = " + f(v) : "FAIL: " + f(v) + " < " + min;
    }

    private String fusion() {
        List<String> plan = eng.fusionPlan(prof);
        boolean conflictHandled = plan.stream().anyMatch(s -> s.contains("conflicts with")) && prof.enabled.contains("cosmic_flight") && !prof.enabled.contains("flight");
        return conflictHandled ? "plan " + plan + "; enabled " + prof.enabled : "FAIL: plan " + plan + " enabled " + prof.enabled;
    }

    /** Performance check: the same power emits fewer particles at a lower effect budget. */
    private void measureFxScale() {
        double old = Fx.scale;
        // Energy Pulse spreads its rings over several ticks, so each budget is measured over 15 ticks.
        prof.cooldownUntil.clear();
        prof.energy = 1000;
        Fx.scale = 0.25;
        long a = Fx.emitted;
        eng.cast(p, prof, "energy_pulse");
        MarvelServer.get().later(l, 15, () -> {
            fxScaleLow = Fx.emitted - a;
            prof.cooldownUntil.clear();
            prof.energy = 1000;
            Fx.scale = 1.5;
            long b = Fx.emitted;
            eng.cast(p, prof, "energy_pulse");
            MarvelServer.get().later(l, 15, () -> {
                fxScaleHigh = Fx.emitted - b;
                Fx.scale = old;
                System.out.println("[ZMF-AUTOTEST] fx budget: energy pulse particles " + fxScaleLow + " at 0.25 vs " + fxScaleHigh + " at 1.5");
                done = true;
            });
        });
    }

    static String f(double v) { return String.format("%.2f", v); }

    public static void placeWaterPool(ServerPlayer p) {
        ServerLevel l = (ServerLevel) p.level();
        BlockPos c = p.blockPosition().offset(6, 0, 0);
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            l.setBlock(c.offset(x, -1, z), Blocks.WATER.defaultBlockState(), 3);
            l.setBlock(c.offset(x, -2, z), Blocks.STONE.defaultBlockState(), 3);
            for (int y = 0; y < 3; y++) l.setBlock(c.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
        }
        p.teleportTo(l, c.getX() + 0.5, c.getY() + 0.3, c.getZ() + 0.5, java.util.Set.of(), 0f, 0f, true);
    }
}

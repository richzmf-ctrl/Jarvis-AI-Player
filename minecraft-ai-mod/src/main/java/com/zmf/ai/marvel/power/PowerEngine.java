package com.zmf.ai.marvel.power;

import com.zmf.ai.marvel.MarvelData;
import com.zmf.ai.marvel.MarvelData.PowerDef;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * PowerDNA V2 + CinematicPowerDNA V1: item-independent superpowers resolved on the integrated
 * server. Every power below changes real game state (attributes, effects, abilities, damage,
 * positions); its particles and sounds are played only after that change succeeded.
 *
 * <p>Profiles are looked up through {@link #profiles} so the same powers work for the user and
 * for AI characters.
 */
public final class PowerEngine {
    public static final String NS = "zmf_marvel";

    /** Honest implementation status per power, shown in the Power Command Center and test report. */
    public static final Map<String, String> STATUS = new LinkedHashMap<>();
    static {
        for (String id : List.of("super_strength", "super_speed", "super_jump", "durability", "regeneration", "flight", "cosmic_flight",
                "teleport", "water_breathing", "repulsor", "unibeam", "energy_shield", "energy_pulse", "energy_absorption", "lightning",
                "fire", "ice", "wind", "chaos_magic", "mystic_shield", "life_drain", "magic_flight", "invisibility", "immortality", "power_fusion"))
            STATUS.put(id, "implemented");
        // Working gameplay, but narrower than the assignment's wording (see each power's limitation text).
        STATUS.put("gamma", "partial");          // real stats + scale; no custom Hulk model
        STATUS.put("water_walking", "partial");  // client-side movement; works in your own game only
        STATUS.put("water", "partial");          // water attack + extinguish; does not move water blocks
        STATUS.put("telekinesis", "partial");    // creatures only, not blocks
        STATUS.put("reality_pulse", "partial");  // affects hostile mobs only; no terrain/weather/time changes
    }

    public interface ProfileLookup { PowerProfile profileOf(LivingEntity e); }

    private final MarvelData data = MarvelData.get();
    private final ProfileLookup profiles;
    /** Messages for the caster (action bar), e.g. why a cast failed. */
    public interface Feedback { void tell(LivingEntity e, String msg, boolean error); }
    private final Feedback feedback;

    private final List<Bolt> bolts = new ArrayList<>();
    private final List<Scheduled> scheduled = new ArrayList<>();
    private final List<Hold> holds = new ArrayList<>();
    private final Map<UUID, MotionState> motion = new HashMap<>();
    /** Successful activations per power since start: evidence for the test report. */
    public final Map<String, Integer> activations = new LinkedHashMap<>();
    /** Damage actually dealt per power (after armor), for the test report. */
    public final Map<String, Double> damageDealt = new LinkedHashMap<>();

    public PowerEngine(ProfileLookup profiles, Feedback feedback) { this.profiles = profiles; this.feedback = feedback; }

    // ------------------------------------------------------------------ unlocking / toggling

    public String unlock(PowerProfile p, String id, long time) {
        PowerDef d = data.power(id);
        if (d == null) return "Unknown power " + id;
        if (p.unlocked.contains(id)) return d.name() + " is already unlocked";
        boolean free = p.god() && p.godNoCost;
        if (!free && p.cores + 1e-9 < d.cost()) return String.format("%s needs %.0f Power Cores (you have %.2f)", d.name(), d.cost(), p.cores);
        if (!free) { p.cores -= d.cost(); p.earnings.add(new PowerProfile.Earning(time, "unlock " + id, -d.cost())); }
        p.unlocked.add(id);
        if (d.active() && !p.wheel.contains(id) && p.wheel.size() < 8) p.wheel.add(id);
        if (p.selected.isEmpty() && d.active()) p.selected = id;
        return null;
    }

    public String unlockEffect(PowerProfile p, String id) {
        MarvelData.EffectDef d = data.effects.get(id);
        if (d == null) return "Unknown effect " + id;
        if (p.effectsUnlocked.contains(id)) return null;
        boolean free = p.god() && p.godNoCost;
        if (!free && p.cores + 1e-9 < d.cost()) return String.format("%s needs %.0f Power Cores", d.name(), d.cost());
        if (!free) p.cores -= d.cost();
        p.effectsUnlocked.add(id);
        return null;
    }

    /** Unlocks every implemented or partially implemented power and effect (God Emperor Mode). */
    public int unlockAll(PowerProfile p) {
        int n = 0;
        for (PowerDef d : data.powers.values()) {
            if (!STATUS.containsKey(d.id())) continue;
            if (p.unlocked.add(d.id())) n++;
            if (d.active() && !p.wheel.contains(d.id()) && p.wheel.size() < 12) p.wheel.add(d.id());
        }
        p.effectsUnlocked.addAll(data.effects.keySet());
        if (p.selected.isEmpty() && !p.wheel.isEmpty()) p.selected = p.wheel.get(0);
        return n;
    }

    /** Switch a sustained power on/off. Returns an error or null. Resolves group conflicts. */
    public String setEnabled(LivingEntity e, PowerProfile p, String id, boolean on) {
        PowerDef d = data.power(id);
        if (d == null || !d.sustained()) return "Not a passive or toggle power";
        if (!p.unlocked.contains(id)) return d.name() + " is locked";
        if (!on) {
            if (p.enabled.remove(id)) onDisabled(e, p, d);
            return null;
        }
        if (p.enabled.contains(id)) return null;
        if (d.toggle() && !(p.god() && p.godNoCooldown) && cooldownLeft(e, p, id) > 0) return d.name() + " is cooling down";
        if (!d.group().isEmpty()) {
            for (String other : List.copyOf(p.enabled)) {
                PowerDef od = data.power(other);
                if (od != null && od.group().equals(d.group())) { p.enabled.remove(other); onDisabled(e, p, od); }
            }
        }
        p.enabled.add(id);
        onEnabled(e, p, d);
        return null;
    }

    private void onEnabled(LivingEntity e, PowerProfile p, PowerDef d) {
        if (!(e.level() instanceof ServerLevel l)) return;
        count(d.id());
        Vec3 c = e.position();
        switch (d.id()) {
            case "gamma" -> {
                applyAttributes(e, p);
                e.heal(10);
                Fx.burst(l, Fx.dust(0x3BD13B, 2.0f), c.add(0, 1, 0), 60, 0.8, 0.1);
                Fx.ring(l, ParticleTypes.EXPLOSION, c.add(0, 0.2, 0), 2.0, 10);
                Fx.sound(l, c, SoundEvents.RAVAGER_ROAR, 1.2f, 0.7f);
            }
            case "flight", "cosmic_flight", "magic_flight" -> {
                Fx.spiral(l, Fx.dust(d.color(), 1.2f), c, 0.8, 2.2, 2, 40, 0);
                Fx.sound(l, c, SoundEvents.BEACON_ACTIVATE, 0.6f, 1.6f);
            }
            case "energy_shield", "mystic_shield" -> {
                Fx.ringFacing(l, Fx.dust(d.color(), 1.0f), c.add(0, 1, 0), e.getLookAngle(), 1.3, 36);
                Fx.sound(l, c, SoundEvents.BEACON_POWER_SELECT, 0.7f, 1.4f);
            }
            case "invisibility" -> Fx.burst(l, ParticleTypes.POOF, c.add(0, 1, 0), 20, 0.4, 0.02);
            case "immortality" -> { Fx.burst(l, ParticleTypes.TOTEM_OF_UNDYING, c.add(0, 1, 0), 60, 0.6, 0.3); Fx.sound(l, c, SoundEvents.TOTEM_USE, 0.6f, 1.2f); }
            default -> Fx.burst(l, Fx.dust(d.color(), 1.0f), c.add(0, 1, 0), 16, 0.5, 0.02);
        }
        applyAttributes(e, p);
        applyFlight(e, p);
    }

    private void onDisabled(LivingEntity e, PowerProfile p, PowerDef d) {
        applyAttributes(e, p);
        applyFlight(e, p);
        if (d.id().equals("invisibility")) e.removeEffect(MobEffects.INVISIBILITY);
        if (d.id().equals("water_breathing")) e.removeEffect(MobEffects.WATER_BREATHING);
        if (d.toggle() && d.cooldown() > 0 && e.level() instanceof ServerLevel l)
            p.cooldownUntil.put(d.id(), l.getGameTime() + d.cooldown());
        if (d.id().equals("gamma") && e.getHealth() > e.getMaxHealth()) e.setHealth(e.getMaxHealth());
    }

    // ------------------------------------------------------------------ per-tick

    private static final class MotionState { Vec3 last; boolean airborne; double peakFall; boolean wasFlying; }

    /** Called every server tick for each entity that has a profile. */
    public void tickEntity(LivingEntity e, PowerProfile p) {
        if (!(e.level() instanceof ServerLevel l) || !e.isAlive()) return;
        long t = l.getGameTime();
        boolean god = p.god();
        // Energy regeneration and toggle drain (once per second).
        if (t % 20 == 0) {
            double drain = 0;
            for (String id : p.enabled) { PowerDef d = data.power(id); if (d != null && d.toggle()) drain += d.energy(); }
            if (god && p.godNoEnergy) drain = 0;
            p.energy = Math.min(p.maxEnergy, p.energy + 2.0 + (p.enabled.contains("regeneration") ? 1 : 0) - drain);
            if (p.energy <= 0) {
                p.energy = 0;
                for (String id : List.copyOf(p.enabled)) {
                    PowerDef d = data.power(id);
                    if (d != null && d.toggle() && d.energy() > 0) { setEnabled(e, p, id, false); feedback.tell(e, d.name() + " switched off: out of energy", true); }
                }
            }
        }
        if (t % 20 == 0) { applyAttributes(e, p); applyFlight(e, p); }
        if (t % 40 == 0) applyEffects(e, p);

        MotionState m = motion.computeIfAbsent(e.getUUID(), k -> new MotionState());
        Vec3 pos = e.position();
        Vec3 vel = m.last == null ? Vec3.ZERO : pos.subtract(m.last);
        m.last = pos;
        double hSpeed = Math.sqrt(vel.x * vel.x + vel.z * vel.z);

        if (p.enabled.contains("regeneration") && e.getHealth() < e.getMaxHealth()) {
            int every = (int) Math.max(10, 40 / p.levelOf("regeneration"));
            if (t % every == 0) {
                e.heal(1.0f);
                count("regeneration");
                Fx.burst(l, Fx.dust(0xFF6B9A, 0.8f), pos.add(0, 1, 0), 6, 0.4, 0.01);
                if (t % (every * 4) == 0) Fx.burst(l, ParticleTypes.HEART, pos.add(0, 2, 0), 1, 0.3, 0);
            }
        }
        if (p.enabled.contains("super_speed") && hSpeed > 0.25 && t % 2 == 0) {
            Fx.burst(l, Fx.dust(0x7FD3FF, 1.0f), pos.add(0, 0.9, 0).subtract(vel.scale(2)), 3, 0.15, 0);
        }
        if (p.enabled.contains("gamma") && t % 10 == 0) Fx.burst(l, Fx.dust(0x3BD13B, 1.4f), pos.add(0, 1.2, 0), 4, 0.6, 0);
        if ((p.enabled.contains("energy_shield") || p.enabled.contains("mystic_shield")) && t % 8 == 0) {
            boolean mystic = p.enabled.contains("mystic_shield");
            Fx.ring(l, Fx.dust(mystic ? 0xFFB000 : 0x6BE3FF, 0.8f), pos.add(0, 0.1 + (t / 8 % 3) * 0.7, 0), 1.0, 14);
            if (mystic && t % 16 == 0) Fx.ringFacing(l, ParticleTypes.ENCHANT, pos.add(0, 1.1, 0).add(e.getLookAngle().scale(0.9)), e.getLookAngle(), 0.9, 16);
        }
        if (p.enabled.contains("immortality") && t % 20 == 0) Fx.burst(l, Fx.dust(0xFFFFFF, 0.7f), pos.add(0, 1, 0), 3, 0.5, 0);

        // Flight trails and landing.
        boolean flying = e instanceof Player pl && pl.getAbilities().flying;
        if (flying && hSpeed + Math.abs(vel.y) > 0.15 && t % 2 == 0) {
            String f = p.enabled.contains("cosmic_flight") ? "cosmic_flight" : p.enabled.contains("magic_flight") ? "magic_flight" : "flight";
            PowerDef fd = data.power(f);
            Fx.burst(l, Fx.dust(fd == null ? 0xBFE6FF : fd.color(), 1.3f), pos.add(0, 0.2, 0).subtract(vel.scale(1.5)), 4, 0.12, 0);
            if (f.equals("cosmic_flight")) Fx.burst(l, ParticleTypes.END_ROD, pos.add(0, 0.5, 0), 1, 0.1, 0.01);
            if (f.equals("magic_flight") && t % 6 == 0) Fx.ring(l, ParticleTypes.ENCHANT, pos.add(0, -0.1, 0), 0.8, 10);
        }
        if (m.wasFlying && !flying && e.onGround()) {
            Fx.ring(l, ParticleTypes.CLOUD, pos.add(0, 0.1, 0), 1.2, 16);
            Fx.sound(l, pos, SoundEvents.BREEZE_LAND, 0.6f, 0.8f);
        }
        m.wasFlying = flying;

        // Super Jump landing shockwave (real knockback on nearby hostiles).
        if (!e.onGround()) { m.airborne = true; m.peakFall = Math.max(m.peakFall, e.fallDistance); }
        else if (m.airborne) {
            if (p.enabled.contains("super_jump") && m.peakFall > 3.5 && !flying) {
                count("super_jump");
                Fx.ring(l, ParticleTypes.EXPLOSION, pos.add(0, 0.2, 0), 2.2, 8);
                Fx.ring(l, ParticleTypes.CLOUD, pos.add(0, 0.1, 0), 3.0, 24);
                Fx.sound(l, pos, SoundEvents.ANVIL_LAND, 0.5f, 0.6f);
                for (LivingEntity v : around(l, e, pos, 4)) if (isHostileTo(v, e)) knockFrom(v, pos, 0.8);
            }
            m.airborne = false; m.peakFall = 0;
        }

        if (p.enabled.contains("invisibility")) keepEffect(e, MobEffects.INVISIBILITY, 0);
        if (p.enabled.contains("water_breathing")) keepEffect(e, MobEffects.WATER_BREATHING, 0);
        if (p.enabled.contains("super_jump")) e.resetFallDistance();
    }

    /** World-level work: projectiles, delayed cinematic steps, telekinesis holds. */
    public void tickWorld(ServerLevel l) {
        long t = l.getGameTime();
        List<Scheduled> due = new ArrayList<>();
        for (Iterator<Scheduled> it = scheduled.iterator(); it.hasNext(); ) {
            Scheduled s = it.next();
            if (s.level != l || s.at > t) continue;
            it.remove();
            due.add(s);
        }
        for (Scheduled s : due) try { s.run.run(); } catch (RuntimeException ex) { System.err.println("[ZMF] power step failed: " + ex); }
        for (Bolt b : List.copyOf(bolts)) if (b.level == l && b.step()) bolts.remove(b);
        for (Hold h : List.copyOf(holds)) if (h.level == l && h.step(t)) holds.remove(h);
    }

    private void schedule(ServerLevel l, int delay, Runnable r) { scheduled.add(new Scheduled(l, l.getGameTime() + delay, r)); }
    private record Scheduled(ServerLevel level, long at, Runnable run) {}

    // ------------------------------------------------------------------ attributes / effects / flight

    private static Identifier mod(String id) { return Identifier.fromNamespaceAndPath(NS, "power/" + id); }

    private void setMod(LivingEntity e, Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr, String id, double amount, AttributeModifier.Operation op, boolean on) {
        AttributeInstance inst = e.getAttribute(attr);
        if (inst == null) return;
        Identifier key = mod(id);
        AttributeModifier cur = inst.getModifier(key);
        if (!on) { if (cur != null) inst.removeModifier(key); return; }
        if (cur != null && cur.amount() == amount && cur.operation() == op) return;
        if (cur != null) inst.removeModifier(key);
        inst.addTransientModifier(new AttributeModifier(key, amount, op));
    }

    public void applyAttributes(LivingEntity e, PowerProfile p) {
        boolean str = p.enabled.contains("super_strength"), spd = p.enabled.contains("super_speed"), jmp = p.enabled.contains("super_jump"),
                dur = p.enabled.contains("durability"), gam = p.enabled.contains("gamma");
        setMod(e, Attributes.ATTACK_DAMAGE, "super_strength", 4 * p.levelOf("super_strength"), AttributeModifier.Operation.ADD_VALUE, str);
        setMod(e, Attributes.ATTACK_KNOCKBACK, "super_strength", 0.6 * p.levelOf("super_strength"), AttributeModifier.Operation.ADD_VALUE, str);
        setMod(e, Attributes.MOVEMENT_SPEED, "super_speed", 0.6 * p.levelOf("super_speed"), AttributeModifier.Operation.ADD_MULTIPLIED_BASE, spd);
        setMod(e, Attributes.STEP_HEIGHT, "super_speed", 0.5, AttributeModifier.Operation.ADD_VALUE, spd);
        setMod(e, Attributes.JUMP_STRENGTH, "super_jump", 0.45 * p.levelOf("super_jump"), AttributeModifier.Operation.ADD_VALUE, jmp);
        setMod(e, Attributes.SAFE_FALL_DISTANCE, "super_jump", 12 * p.levelOf("super_jump"), AttributeModifier.Operation.ADD_VALUE, jmp);
        setMod(e, Attributes.ARMOR, "durability", 6 * p.levelOf("durability"), AttributeModifier.Operation.ADD_VALUE, dur);
        setMod(e, Attributes.ARMOR_TOUGHNESS, "durability", 4 * p.levelOf("durability"), AttributeModifier.Operation.ADD_VALUE, dur);
        setMod(e, Attributes.KNOCKBACK_RESISTANCE, "durability", 0.4, AttributeModifier.Operation.ADD_VALUE, dur);
        setMod(e, Attributes.SCALE, "gamma", 0.6, AttributeModifier.Operation.ADD_VALUE, gam);
        setMod(e, Attributes.ATTACK_DAMAGE, "gamma", 8 * p.levelOf("gamma"), AttributeModifier.Operation.ADD_VALUE, gam);
        setMod(e, Attributes.ARMOR, "gamma", 8, AttributeModifier.Operation.ADD_VALUE, gam);
        setMod(e, Attributes.MAX_HEALTH, "gamma", 20, AttributeModifier.Operation.ADD_VALUE, gam);
        setMod(e, Attributes.MOVEMENT_SPEED, "gamma", 0.15, AttributeModifier.Operation.ADD_MULTIPLIED_BASE, gam);
        setMod(e, Attributes.JUMP_STRENGTH, "gamma", 0.3, AttributeModifier.Operation.ADD_VALUE, gam);
    }

    /** Server-authoritative flight: Minecraft's own player abilities (mayfly) are switched on. */
    public void applyFlight(LivingEntity e, PowerProfile p) {
        if (!(e instanceof ServerPlayer sp) || sp.isCreative() || sp.isSpectator()) return;
        String f = p.enabled.contains("cosmic_flight") ? "cosmic_flight" : p.enabled.contains("magic_flight") ? "magic_flight"
                : p.enabled.contains("flight") ? "flight" : null;
        boolean may = f != null || (p.god() && p.godFreeFlight);
        var ab = sp.getAbilities();
        float speed = f == null ? (may ? 0.1f : 0.05f) : (float) Math.min(0.3, 0.05 * data.power(f).strength() * p.levelOf(f));
        boolean changed = ab.mayfly != may || (may && Math.abs(ab.getFlyingSpeed() - speed) > 1e-4);
        if (!changed) return;
        ab.mayfly = may;
        if (!may) ab.flying = false;
        ab.setFlyingSpeed(may ? speed : 0.05f);
        sp.onUpdateAbilities();
    }

    private void applyEffects(LivingEntity e, PowerProfile p) {
        for (String id : p.effectsOn) {
            MarvelData.EffectDef d = data.effects.get(id);
            if (d == null || !p.effectsUnlocked.contains(id)) continue;
            Holder<MobEffect> h = effect(d.effect());
            if (h == null) continue;
            int maxAmp = p.god() && p.godNoLimits ? 9 : d.maxAmplifier();
            int amp = Math.max(0, Math.min(maxAmp, p.effectAmp.getOrDefault(id, 0)));
            MobEffectInstance cur = e.getEffect(h);
            if (cur == null || cur.getAmplifier() != amp || cur.getDuration() < 200)
                e.addEffect(new MobEffectInstance(h, id.equals("night_vision") ? 400 : 300, amp, true, false, true));
        }
    }

    public void removeEffectModule(LivingEntity e, String id) {
        MarvelData.EffectDef d = data.effects.get(id);
        Holder<MobEffect> h = d == null ? null : effect(d.effect());
        if (h != null) e.removeEffect(h);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static Holder<MobEffect> effect(String id) {
        return (Holder<MobEffect>) (Holder) BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(id)).orElse(null);
    }

    private static void keepEffect(LivingEntity e, Holder<MobEffect> h, int amp) {
        MobEffectInstance cur = e.getEffect(h);
        if (cur == null || cur.getDuration() < 100) e.addEffect(new MobEffectInstance(h, 260, amp, true, false, true));
    }

    // ------------------------------------------------------------------ damage hook

    /** Called from the LivingEntity.hurtServer mixin. Returns the damage to apply (0 = blocked). */
    public float modifyDamage(LivingEntity victim, DamageSource src, float amount) {
        float out = amount;
        if (!(victim.level() instanceof ServerLevel l)) return out;
        PowerProfile p = profiles.profileOf(victim);
        if (p != null && !src.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            Vec3 c = victim.position().add(0, 1, 0);
            if (p.enabled.contains("immortality") || (p.god() && p.godNoDamage)) {
                if (l.getGameTime() % 5 == 0) Fx.burst(l, ParticleTypes.TOTEM_OF_UNDYING, c, 6, 0.4, 0.2);
                count("immortality");
                return 0;
            }
            if (p.enabled.contains("energy_absorption") && (src.is(DamageTypeTags.IS_FIRE) || src.is(DamageTypeTags.IS_LIGHTNING)
                    || src.is(DamageTypeTags.IS_EXPLOSION) || src.is(DamageTypeTags.WITCH_RESISTANT_TO))) {
                p.energy = Math.min(p.maxEnergy, p.energy + amount * 5);
                count("energy_absorption");
                Fx.burst(l, Fx.dust(0xFF9F1C, 1.2f), c, 14, 0.5, 0.05);
                victim.clearFire();
                return 0;
            }
            if (src.is(DamageTypeTags.IS_LIGHTNING) && p.unlocked.contains("lightning")) return 0; // Thor is not hurt by his own storm
            boolean es = p.enabled.contains("energy_shield"), ms = p.enabled.contains("mystic_shield");
            if (es || ms) {
                String id = es ? "energy_shield" : "mystic_shield";
                if (src.is(DamageTypeTags.IS_PROJECTILE)) {
                    count(id);
                    Fx.ringFacing(l, Fx.dust(data.power(id).color(), 1.2f), c, src.getSourcePosition() == null ? victim.getLookAngle() : src.getSourcePosition().subtract(c), 1.0, 20);
                    Fx.sound(l, c, SoundEvents.SHIELD_BLOCK, 0.8f, 1.5f);
                    return 0;
                }
                double s = Math.min(0.9, data.power(id).strength() * p.levelOf(id));
                out *= (float) (1 - s);
                count(id);
                Fx.burst(l, Fx.dust(data.power(id).color(), 1.0f), c, 8, 0.6, 0.02);
            }
            if (p.enabled.contains("durability")) out *= (float) Math.max(0.4, 1 - 0.2 * p.levelOf("durability"));
        }
        // Attacker side: Super Strength / Gamma impact effects on a real melee hit.
        if (src.getEntity() instanceof LivingEntity att && src.getDirectEntity() == att) {
            PowerProfile ap = profiles.profileOf(att);
            if (ap != null && (ap.enabled.contains("super_strength") || ap.enabled.contains("gamma"))) {
                count(ap.enabled.contains("gamma") ? "gamma" : "super_strength");
                Vec3 at = victim.position().add(0, victim.getBbHeight() / 2, 0);
                Fx.burst(l, ParticleTypes.CRIT, at, 12, 0.3, 0.3);
                Fx.burst(l, ParticleTypes.EXPLOSION, at, 1, 0, 0);
                Fx.sound(l, at, SoundEvents.GENERIC_EXPLODE, 0.3f, 1.6f);
                damageDealt.merge(ap.enabled.contains("gamma") ? "gamma" : "super_strength", (double) out, Double::sum);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ casting

    public long cooldownLeft(LivingEntity e, PowerProfile p, String id) {
        Long until = p.cooldownUntil.get(id);
        return until == null ? 0 : Math.max(0, until - e.level().getGameTime());
    }

    /** Casts an active power. Returns null on success or the reason it failed (nothing happens then). */
    public String cast(LivingEntity e, PowerProfile p, String id) {
        PowerDef d = data.power(id);
        if (d == null) return "Unknown power";
        if (!p.unlocked.contains(id)) return d.name() + " is locked";
        if (!d.active()) return setEnabled(e, p, id, !p.enabled.contains(id));
        if (!(e.level() instanceof ServerLevel l)) return "Not in a world";
        boolean god = p.god();
        long cd = cooldownLeft(e, p, id);
        if (cd > 0 && !(god && p.godNoCooldown)) return String.format("%s ready in %.1fs", d.name(), cd / 20.0);
        if (p.energy < d.energy() && !(god && p.godNoEnergy)) return String.format("%s needs %.0f energy", d.name(), d.energy());
        double lvl = p.levelOf(id);
        String err = switch (id) {
            case "teleport" -> teleport(l, e, d, lvl);
            case "repulsor" -> launch(l, e, p, d, lvl, 2.2, 0, Fx.dust(0xFFE27A, 1.0f), ParticleTypes.END_ROD, v -> { }, SoundEvents.FIRECHARGE_USE);
            case "fire" -> launch(l, e, p, d, lvl, 1.6, 0, ParticleTypes.FLAME, ParticleTypes.SMALL_FLAME, v -> v.igniteForSeconds(5), SoundEvents.BLAZE_SHOOT.value());
            case "ice" -> launch(l, e, p, d, lvl, 1.6, 0, ParticleTypes.SNOWFLAKE, Fx.dust(0xB5F0FF, 1.0f), v -> {
                v.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 120, 2));
                v.setTicksFrozen(Math.max(v.getTicksFrozen(), 200));
            }, SoundEvents.SNOW_GOLEM_SHOOT);
            case "water" -> water(l, e, p, d, lvl);
            case "chaos_magic" -> chaos(l, e, p, d, lvl);
            case "unibeam" -> unibeam(l, e, p, d, lvl);
            case "energy_pulse" -> pulse(l, e, d, lvl);
            case "lightning" -> lightning(l, e, d);
            case "wind" -> wind(l, e, d, lvl);
            case "telekinesis" -> telekinesis(l, e, d);
            case "life_drain" -> drain(l, e, d, lvl);
            case "reality_pulse" -> realityPulse(l, e, d, lvl);
            case "power_fusion" -> fusion(e, p);
            default -> "Not implemented";
        };
        if (err != null) return err;
        if (!(god && p.godNoEnergy)) p.energy -= d.energy();
        if (!(god && p.godNoCooldown)) p.cooldownUntil.put(id, l.getGameTime() + d.cooldown());
        count(id);
        return null;
    }

    private void count(String id) { activations.merge(id, 1, Integer::sum); }

    private Vec3 hand(LivingEntity e) {
        Vec3 look = e.getLookAngle();
        Vec3 right = new Vec3(-look.z, 0, look.x).normalize();
        return e.getEyePosition().add(look.scale(0.6)).add(right.scale(0.35)).add(0, -0.35, 0);
    }

    private String teleport(ServerLevel l, LivingEntity e, PowerDef d, double lvl) {
        double range = d.range() * Math.min(2, lvl);
        Vec3 from = e.getEyePosition(), to = from.add(e.getLookAngle().scale(range));
        BlockHitResult hit = l.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, e));
        BlockPos target = hit.getType() == HitResult.Type.MISS ? BlockPos.containing(to) : hit.getBlockPos().relative(hit.getDirection());
        BlockPos stand = null;
        for (int dy = 0; dy <= 3 && stand == null; dy++) {
            for (int down = 0; down <= 4 && stand == null; down++) {
                BlockPos p = target.above(dy).below(down);
                if (l.getBlockState(p).getCollisionShape(l, p).isEmpty() && l.getBlockState(p.above()).getCollisionShape(l, p.above()).isEmpty()
                        && !l.getBlockState(p.below()).getCollisionShape(l, p.below()).isEmpty() && l.getFluidState(p).isEmpty()) stand = p;
            }
        }
        if (stand == null) return "No safe place to teleport to there";
        Vec3 start = e.position();
        Vec3 dest = new Vec3(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        if (!e.teleportTo(l, dest.x, dest.y, dest.z, java.util.Set.of(), e.getYRot(), e.getXRot(), true)) return "Teleport refused";
        e.resetFallDistance();
        Fx.burst(l, ParticleTypes.REVERSE_PORTAL, start.add(0, 1, 0), 50, 0.4, 0.05);
        Fx.spiral(l, Fx.dust(0xB05CFF, 1.2f), start, 0.7, 2, 2, 30, 0);
        Fx.burst(l, ParticleTypes.PORTAL, dest.add(0, 1, 0), 60, 0.5, 0.4);
        Fx.sound(l, start, SoundEvents.ENDERMAN_TELEPORT, 0.8f, 1.2f);
        Fx.sound(l, dest, SoundEvents.ENDERMAN_TELEPORT, 0.8f, 0.9f);
        return null;
    }

    private String launch(ServerLevel l, LivingEntity e, PowerProfile p, PowerDef d, double lvl, double speed, int delay,
                          ParticleOptions trail, ParticleOptions trail2, java.util.function.Consumer<LivingEntity> onHit, net.minecraft.sounds.SoundEvent sound) {
        Vec3 start = hand(e);
        Fx.burst(l, trail2, start, 8, 0.1, 0.05);
        Fx.sound(l, start, sound, 0.8f, 1.2f);
        bolts.add(new Bolt(l, e, d, start, e.getLookAngle().scale(speed), d.strength() * lvl, d.range(), trail, trail2, onHit, d.id()));
        return null;
    }

    private String water(ServerLevel l, LivingEntity e, PowerProfile p, PowerDef d, double lvl) {
        // Clear nearby fire (water control) and fire a water blast.
        BlockPos c = e.blockPosition();
        int cleared = 0;
        for (BlockPos q : BlockPos.betweenClosed(c.offset(-4, -2, -4), c.offset(4, 3, 4)))
            if (l.getBlockState(q).is(Blocks.FIRE)) { l.removeBlock(q, false); cleared++; }
        if (cleared > 0) Fx.sound(l, e.position(), SoundEvents.FIRE_EXTINGUISH, 0.8f, 1.0f);
        e.clearFire();
        return launch(l, e, p, d, lvl, 1.4, 0, ParticleTypes.SPLASH, Fx.dust(0x2E7BFF, 1.3f), v -> {
            v.clearFire();
            Vec3 dir = v.position().subtract(e.position()).normalize();
            v.push(dir.x * 1.2, 0.4, dir.z * 1.2);
            v.syncVelocity = true;
        }, SoundEvents.GENERIC_SPLASH);
    }

    private String chaos(ServerLevel l, LivingEntity e, PowerProfile p, PowerDef d, double lvl) {
        // Cinematic casting: energy gathers around the hands for 10 ticks, then the sphere is released.
        boolean skip = p.skipCinematics;
        int charge = skip ? 0 : 10;
        if (!skip) for (int i = 0; i < charge; i += 2) {
            int k = i;
            schedule(l, i, () -> {
                if (!e.isAlive()) return;
                Vec3 h = hand(e);
                Fx.spiral(l, Fx.dust(0xFF1F3D, 0.9f), h.add(0, -0.3, 0), 0.35 - k * 0.025, 0.6, 1.5, 12, k * 0.7);
                Fx.burst(l, ParticleTypes.WITCH, h, 3, 0.15, 0.01);
            });
        }
        if (!skip) Fx.sound(l, e.position(), SoundEvents.EVOKER_PREPARE_ATTACK, 0.8f, 1.3f);
        schedule(l, charge, () -> {
            if (!e.isAlive()) return;
            Vec3 h = hand(e);
            Fx.burst(l, Fx.dust(0xFF1F3D, 2.0f), h, 10, 0.08, 0);
            bolts.add(new Bolt(l, e, d, h, e.getLookAngle().scale(1.8), d.strength() * lvl, d.range(), Fx.dust(0xFF1F3D, 1.6f), ParticleTypes.WITCH, v -> {}, d.id()));
            Fx.sound(l, h, SoundEvents.EVOKER_CAST_SPELL, 1.0f, 1.0f);
        });
        return null;
    }

    private String unibeam(ServerLevel l, LivingEntity e, PowerProfile p, PowerDef d, double lvl) {
        int charge = p.skipCinematics ? 0 : 20;
        if (charge > 0) {
            Fx.sound(l, e.position(), SoundEvents.BEACON_POWER_SELECT, 1.0f, 0.6f);
            for (int i = 0; i < charge; i += 2) {
                int k = i;
                schedule(l, i, () -> {
                    if (!e.isAlive()) return;
                    Vec3 chest = e.position().add(0, e.getBbHeight() * 0.65, 0).add(e.getLookAngle().scale(0.4));
                    Fx.ringFacing(l, Fx.dust(0xE8F6FF, 0.8f), chest, e.getLookAngle(), 0.9 - k * 0.04, 14);
                });
            }
        }
        schedule(l, charge, () -> {
            if (!e.isAlive()) return;
            Vec3 from = e.position().add(0, e.getBbHeight() * 0.65, 0);
            Vec3 dir = e.getLookAngle();
            Vec3 to = from.add(dir.scale(d.range()));
            BlockHitResult bh = l.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, e));
            if (bh.getType() != HitResult.Type.MISS) to = bh.getLocation();
            final Vec3 end = to;
            AABB box = new AABB(from, end).inflate(1.5);
            double total = 0;
            for (LivingEntity v : l.getEntitiesOfClass(LivingEntity.class, box, v -> v != e && v.isAlive())) {
                Vec3 c = v.position().add(0, v.getBbHeight() / 2, 0);
                if (distanceToSegment(c, from, end) > 1.2 + v.getBbWidth() / 2) continue;
                float before = v.getHealth();
                v.hurtServer(l, l.damageSources().indirectMagic(e, e), (float) (d.strength() * lvl));
                total += Math.max(0, before - v.getHealth());
            }
            damageDealt.merge("unibeam", total, Double::sum);
            Fx.line(l, ParticleTypes.END_ROD, from, end, 0.35);
            Fx.line(l, Fx.dust(0x9FE8FF, 1.8f), from, end, 0.5);
            Fx.burst(l, ParticleTypes.EXPLOSION, end, 2, 0.3, 0);
            Fx.sound(l, from, SoundEvents.WARDEN_SONIC_BOOM, 0.8f, 1.6f);
        });
        return null;
    }

    private String pulse(ServerLevel l, LivingEntity e, PowerDef d, double lvl) {
        Vec3 c = e.position();
        double r = d.range() * Math.min(1.5, lvl);
        double total = 0;
        for (LivingEntity v : around(l, e, c, r)) {
            if (!isHostileTo(v, e)) continue;
            float before = v.getHealth();
            v.hurtServer(l, l.damageSources().indirectMagic(e, e), (float) (d.strength() * lvl));
            total += Math.max(0, before - v.getHealth());
            knockFrom(v, c, 1.2);
        }
        damageDealt.merge("energy_pulse", total, Double::sum);
        for (int i = 0; i < 6; i++) {
            int k = i;
            schedule(l, i, () -> Fx.ring(l, Fx.dust(0xFFD84A, 1.5f), c.add(0, 0.6, 0), r * (k + 1) / 6.0, 20 + k * 6));
        }
        Fx.sound(l, c, SoundEvents.GENERIC_EXPLODE, 0.6f, 1.8f);
        return null;
    }

    private String lightning(ServerLevel l, LivingEntity e, PowerDef d) {
        HitResult hit = e.pick(d.range(), 1.0f, false);
        Vec3 at;
        EntityHitResult eh = entityInSight(l, e, d.range());
        if (eh != null) at = eh.getEntity().position();
        else if (hit.getType() == HitResult.Type.BLOCK) at = hit.getLocation();
        else return "Look at a block or creature within " + (int) d.range() + " blocks";
        LightningBolt bolt = net.minecraft.world.entity.EntityTypes.LIGHTNING_BOLT.create(l, EntitySpawnReason.TRIGGERED);
        if (bolt == null) return "Lightning unavailable";
        bolt.snapTo(at.x, at.y, at.z);
        if (e instanceof ServerPlayer sp) bolt.setCause(sp);
        if (!l.addFreshEntity(bolt)) return "Lightning could not be summoned here";
        Fx.burst(l, ParticleTypes.ELECTRIC_SPARK, hand(e), 20, 0.2, 0.2);
        Fx.line(l, ParticleTypes.ELECTRIC_SPARK, hand(e), at.add(0, 1, 0), 0.8);
        return null;
    }

    private String wind(ServerLevel l, LivingEntity e, PowerDef d, double lvl) {
        Vec3 c = e.getEyePosition(), dir = e.getLookAngle();
        int moved = 0;
        for (LivingEntity v : around(l, e, e.position(), d.range())) {
            Vec3 to = v.position().add(0, v.getBbHeight() / 2, 0).subtract(c);
            if (to.length() < 0.1 || to.normalize().dot(dir) < 0.5) continue;
            Vec3 push = dir.scale(d.strength() * lvl * 0.6).add(0, 0.35, 0);
            v.push(push.x, push.y, push.z);
            v.syncVelocity = true;
            moved++;
        }
        for (int i = 1; i <= 5; i++) {
            int k = i;
            schedule(l, i, () -> Fx.ringFacing(l, ParticleTypes.CLOUD, c.add(dir.scale(k * 1.6)), dir, 0.4 + k * 0.35, 10 + k * 3));
        }
        Fx.burst(l, ParticleTypes.GUST, c.add(dir.scale(2)), 2, 0.3, 0);
        Fx.sound(l, c, SoundEvents.BREEZE_WIND_CHARGE_BURST, 1.0f, 1.0f);
        activations.merge("wind_targets", moved, Integer::sum);
        return null;
    }

    private String telekinesis(ServerLevel l, LivingEntity e, PowerDef d) {
        EntityHitResult eh = entityInSight(l, e, d.range());
        if (eh == null || !(eh.getEntity() instanceof LivingEntity v) || v instanceof Player) return "Look at a creature to lift it";
        holds.add(new Hold(l, e, v, l.getGameTime() + 100));
        Fx.line(l, Fx.dust(0xFF4FD8, 1.0f), hand(e), v.position().add(0, v.getBbHeight() / 2, 0), 0.5);
        Fx.sound(l, v.position(), SoundEvents.ILLUSIONER_CAST_SPELL, 0.8f, 1.4f);
        return null;
    }

    private String drain(ServerLevel l, LivingEntity e, PowerDef d, double lvl) {
        EntityHitResult eh = entityInSight(l, e, d.range());
        LivingEntity target = eh != null && eh.getEntity() instanceof LivingEntity v && isHostileTo(v, e) ? v : null;
        if (target == null) {
            for (LivingEntity v : around(l, e, e.position(), d.range()))
                if (isHostileTo(v, e) && (target == null || v.distanceToSqr(e) < target.distanceToSqr(e))) target = v;
        }
        if (target == null) return "No hostile creature to drain nearby";
        LivingEntity t = target;
        double perPulse = d.strength() * lvl / 6.0;
        for (int i = 0; i < 6; i++) {
            schedule(l, i * 10, () -> {
                if (!t.isAlive() || !e.isAlive() || t.distanceToSqr(e) > d.range() * d.range() * 1.5) return;
                float before = t.getHealth();
                t.hurtServer(l, l.damageSources().indirectMagic(e, e), (float) perPulse);
                float dealt = Math.max(0, before - t.getHealth());
                e.heal(dealt);
                damageDealt.merge("life_drain", (double) dealt, Double::sum);
                Fx.line(l, Fx.dust(0x8B0000, 1.2f), t.position().add(0, t.getBbHeight() / 2, 0), e.position().add(0, 1.2, 0), 0.4);
                Fx.burst(l, ParticleTypes.DAMAGE_INDICATOR, t.position().add(0, t.getBbHeight(), 0), 2, 0.2, 0.1);
            });
        }
        Fx.sound(l, e.position(), SoundEvents.EVOKER_PREPARE_WOLOLO, 0.8f, 0.6f);
        return null;
    }

    private String realityPulse(ServerLevel l, LivingEntity e, PowerDef d, double lvl) {
        Vec3 c = e.position();
        int n = 0;
        for (LivingEntity v : around(l, e, c, d.range() * Math.min(1.5, lvl))) {
            if (!isHostileTo(v, e)) continue;
            v.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 300, 2));
            v.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 300, 1));
            v.addEffect(new MobEffectInstance(MobEffects.GLOWING, 300, 0));
            v.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 60, 0));
            n++;
        }
        for (int i = 0; i < 8; i++) {
            int k = i;
            schedule(l, i * 2, () -> {
                Fx.ring(l, Fx.dust(0x3BFF7A, 1.6f), c.add(0, 0.2 + k * 0.3, 0), d.range() * (k + 1) / 8.0, 24);
                Fx.ring(l, ParticleTypes.END_ROD, c.add(0, 0.1, 0), d.range() * (k + 1) / 8.0, 8);
            });
        }
        Fx.sound(l, c, SoundEvents.ZOMBIE_VILLAGER_CURE, 0.7f, 1.5f);
        activations.merge("reality_pulse_targets", n, Integer::sum);
        return null;
    }

    /** Power Fusion: enables the saved loadout; incompatible pairs keep the more powerful one. */
    public String fusion(LivingEntity e, PowerProfile p) {
        List<String> report = fusionPlan(p);
        if (report.isEmpty()) return "Your fusion loadout is empty: add unlocked powers in the Power Command Center";
        for (String id : p.loadout) {
            PowerDef d = data.power(id);
            if (d == null || !p.unlocked.contains(id) || !d.sustained()) continue;
            if (resolvedOut(p, id)) continue;
            setEnabled(e, p, id, true);
        }
        List<String> actives = new ArrayList<>();
        for (String id : p.loadout) { PowerDef d = data.power(id); if (d != null && d.active() && p.unlocked.contains(id)) actives.add(id); }
        if (!actives.isEmpty()) { p.wheel.removeAll(actives); p.wheel.addAll(0, actives); p.selected = actives.get(0); }
        if (e.level() instanceof ServerLevel l) {
            Vec3 c = e.position();
            Fx.spiral(l, Fx.dust(0x3BFF7A, 1.4f), c, 1.0, 2.4, 3, 60, 0);
            Fx.spiral(l, Fx.dust(0xFFFFFF, 1.0f), c, 1.0, 2.4, 3, 60, Math.PI);
            Fx.sound(l, c, SoundEvents.BEACON_ACTIVATE, 1.0f, 0.8f);
        }
        feedback.tell(e, "Power Fusion: " + String.join(", ", report), false);
        return null;
    }

    /** Describes what fusion would do, including conflicts it resolves. */
    public List<String> fusionPlan(PowerProfile p) {
        List<String> out = new ArrayList<>();
        Map<String, String> bestInGroup = new HashMap<>();
        for (String id : p.loadout) {
            PowerDef d = data.power(id);
            if (d == null || !p.unlocked.contains(id) || d.id().equals("power_fusion")) continue;
            if (!d.group().isEmpty()) {
                String cur = bestInGroup.get(d.group());
                if (cur == null || data.power(cur).cost() < d.cost()) bestInGroup.put(d.group(), id);
            }
        }
        for (String id : p.loadout) {
            PowerDef d = data.power(id);
            if (d == null) continue;
            if (!p.unlocked.contains(id)) { out.add(d.name() + " (locked, skipped)"); continue; }
            if (d.id().equals("power_fusion")) continue;
            if (!d.group().isEmpty() && !bestInGroup.get(d.group()).equals(id)) {
                out.add(d.name() + " (conflicts with " + data.power(bestInGroup.get(d.group())).name() + ", skipped)");
                continue;
            }
            out.add(d.name());
        }
        return out;
    }

    private boolean resolvedOut(PowerProfile p, String id) {
        PowerDef d = data.power(id);
        if (d.group().isEmpty()) return false;
        for (String o : p.loadout) {
            PowerDef od = data.power(o);
            if (od != null && !o.equals(id) && p.unlocked.contains(o) && od.group().equals(d.group()) && od.cost() > d.cost()) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ helpers

    public static boolean isHostileTo(LivingEntity v, LivingEntity caster) {
        if (v == caster || !v.isAlive()) return false;
        if (v instanceof Enemy) return true;
        if (v instanceof Mob m && m.getTarget() == caster) return true;
        return caster instanceof Mob cm && cm.getTarget() == v;
    }

    private static List<LivingEntity> around(ServerLevel l, LivingEntity e, Vec3 c, double r) {
        return l.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(r), v -> v != e && v.isAlive() && v.position().distanceTo(c) <= r);
    }

    private static void knockFrom(LivingEntity v, Vec3 c, double strength) {
        Vec3 d = v.position().subtract(c);
        if (d.lengthSqr() < 1e-4) d = new Vec3(0, 0, 1);
        d = d.normalize();
        v.push(d.x * strength, 0.35 * strength, d.z * strength);
        v.syncVelocity = true;
    }

    private static EntityHitResult entityInSight(ServerLevel l, LivingEntity e, double range) {
        Vec3 from = e.getEyePosition(), to = from.add(e.getLookAngle().scale(range));
        BlockHitResult bh = l.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, e));
        if (bh.getType() != HitResult.Type.MISS) to = bh.getLocation();
        return ProjectileUtil.getEntityHitResult(l, e, from, to, new AABB(from, to).inflate(1.0), x -> x instanceof LivingEntity && x != e && x.isAlive(), 0.6f);
    }

    static double distanceToSegment(Vec3 p, Vec3 a, Vec3 b) {
        Vec3 ab = b.subtract(a);
        double t = ab.lengthSqr() < 1e-6 ? 0 : Math.max(0, Math.min(1, p.subtract(a).dot(ab) / ab.lengthSqr()));
        return p.distanceTo(a.add(ab.scale(t)));
    }

    /** A travelling energy projectile; damage is applied when it actually touches a creature. */
    private final class Bolt {
        final ServerLevel level; final LivingEntity owner; final PowerDef def; Vec3 pos; final Vec3 vel; final double damage, range;
        final ParticleOptions trail, trail2; final java.util.function.Consumer<LivingEntity> onHit; final String id;
        double travelled;

        Bolt(ServerLevel level, LivingEntity owner, PowerDef def, Vec3 pos, Vec3 vel, double damage, double range,
             ParticleOptions trail, ParticleOptions trail2, java.util.function.Consumer<LivingEntity> onHit, String id) {
            this.level = level; this.owner = owner; this.def = def; this.pos = pos; this.vel = vel; this.damage = damage; this.range = range;
            this.trail = trail; this.trail2 = trail2; this.onHit = onHit; this.id = id;
        }

        /** Returns true when finished. */
        boolean step() {
            Vec3 next = pos.add(vel);
            BlockHitResult bh = level.clip(new ClipContext(pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
            Vec3 end = bh.getType() == HitResult.Type.MISS ? next : bh.getLocation();
            EntityHitResult eh = ProjectileUtil.getEntityHitResult(level, owner, pos, end, new AABB(pos, end).inflate(0.6),
                    x -> x instanceof LivingEntity && x != owner && x.isAlive() && !x.isSpectator(), 0.4f);
            Fx.line(level, trail, pos, eh != null ? eh.getLocation() : end, 0.3);
            if (level.getGameTime() % 2 == 0) Fx.burst(level, trail2, end, 1, 0.05, 0.01);
            if (eh != null && eh.getEntity() instanceof LivingEntity v) {
                float before = v.getHealth();
                boolean hurt = v.hurtServer(level, level.damageSources().indirectMagic(owner, owner), (float) damage);
                if (hurt) {
                    damageDealt.merge(id, (double) Math.max(0, before - v.getHealth()), Double::sum);
                    onHit.accept(v);
                    Vec3 at = v.position().add(0, v.getBbHeight() / 2, 0);
                    Fx.burst(level, trail, at, 24, 0.35, 0.15);
                    Fx.burst(level, ParticleTypes.EXPLOSION, at, 1, 0, 0);
                    Fx.sound(level, at, SoundEvents.GENERIC_EXPLODE, 0.4f, 1.7f);
                } else {
                    Fx.burst(level, ParticleTypes.SMOKE, eh.getLocation(), 6, 0.1, 0.02);
                }
                return true;
            }
            travelled += end.distanceTo(pos);
            pos = end;
            if (bh.getType() != HitResult.Type.MISS) {
                Fx.burst(level, trail, end, 10, 0.2, 0.05);
                return true;
            }
            return travelled >= range;
        }
    }

    /** Telekinesis: keeps a creature floating in front of the caster, then throws it. */
    private final class Hold {
        final ServerLevel level; final LivingEntity owner, target; final long until;
        Hold(ServerLevel level, LivingEntity owner, LivingEntity target, long until) { this.level = level; this.owner = owner; this.target = target; this.until = until; }

        boolean step(long t) {
            if (!owner.isAlive() || !target.isAlive()) return true;
            // Held one block above the caster's line of sight so the creature visibly floats off the ground.
            Vec3 point = owner.getEyePosition().add(owner.getLookAngle().scale(4)).add(0, 1.0, 0);
            if (t >= until) {
                Vec3 throwV = owner.getLookAngle().scale(1.6).add(0, 0.3, 0);
                target.setDeltaMovement(throwV);
                target.syncVelocity = true;
                Fx.burst(level, Fx.dust(0xFF4FD8, 1.4f), target.position().add(0, 1, 0), 20, 0.4, 0.1);
                return true;
            }
            Vec3 v = point.subtract(target.position().add(0, target.getBbHeight() / 2, 0)).scale(0.35);
            target.setDeltaMovement(v);
            target.syncVelocity = true;
            target.resetFallDistance();
            if (t % 3 == 0) Fx.ring(level, Fx.dust(0xFF4FD8, 0.9f), target.position().add(0, target.getBbHeight() / 2, 0), 0.8, 10);
            return false;
        }
    }

    public Function<String, String> statusOf() { return id -> STATUS.getOrDefault(id, "unavailable"); }
}

package com.zmftechnologies.marvelai.power;

import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.engines.data.HeroPreset;
import com.zmftechnologies.marvelai.engines.data.PowerDef;
import com.zmftechnologies.marvelai.engines.power.PowerRules;
import com.zmftechnologies.marvelai.engines.universe.PlayerRecord;
import com.zmftechnologies.marvelai.engines.universe.UniverseState;
import com.zmftechnologies.marvelai.util.Fx;
import com.zmftechnologies.marvelai.util.Scheduler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.*;

import java.util.*;

/**
 * ZMF PowerDNA V2 runtime: unlocks, passives, toggles, active abilities, cooldowns, energy and fusion.
 * Works for the user (ServerPlayer) and AI inhabitants (any LivingEntity) through the same code path.
 */
public final class PowerService {
	public static final double MAX_ENERGY = 100;
	private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
	private final Map<UUID, Long> immortalityReady = new HashMap<>();

	public enum Outcome { OK, LOCKED, DISABLED, COOLDOWN, NO_ENERGY, NO_TARGET, INVALID }

	public record Result(Outcome outcome, String message) {
		static Result ok(String m) { return new Result(Outcome.OK, m); }
		static Result fail(Outcome o, String m) { return new Result(o, m); }
	}

	private static UniverseState.Rules rules() { return MarvelRuntime.universe().state().rules; }

	public static int energyColor(PlayerRecord rec, int fallback) {
		return MarvelRuntime.presets().hero(rec.heroId).map(HeroPreset::energyColorRgb).orElse(fallback);
	}

	private int level(PlayerRecord rec, String id) { return rules().maxStrength ? 3 : Math.max(1, Math.min(3, rec.level(id))); }

	// ---------------------------------------------------------------- activation

	public Result activate(LivingEntity caster, PlayerRecord rec, String id, double strengthMul) {
		PowerDef d = MarvelRuntime.presets().power(id).orElse(null);
		if (d == null) return Result.fail(Outcome.INVALID, "Unknown power " + id);
		if (!rec.hasPower(id)) return Result.fail(Outcome.LOCKED, d.name() + " is locked (" + fmt(d.cost()) + " Power Cores)");
		if (!rec.powerEnabled(id)) return Result.fail(Outcome.DISABLED, d.name() + " is disabled in the Power Command Center");
		if (d.isPassive()) return Result.fail(Outcome.INVALID, d.name() + " is always active once unlocked");
		if (d.isToggle()) return toggle(caster, rec, d);
		long now = caster.level().getGameTime();
		long ready = cooldowns.getOrDefault(caster.getUUID(), Map.of()).getOrDefault(id, 0L);
		if (!rules().cooldownsDisabled && now < ready) return Result.fail(Outcome.COOLDOWN, d.name() + " ready in " + fmt((ready - now) / 20.0) + "s");
		if (!rules().unlimitedEnergy && rec.energy < d.energyCost()) return Result.fail(Outcome.NO_ENERGY, "Not enough energy for " + d.name());
		boolean done = execute(caster, rec, d, strengthMul * (0.75 + 0.25 * level(rec, id)));
		if (!done) return Result.fail(Outcome.NO_TARGET, d.name() + ": no valid target");
		if (!rules().unlimitedEnergy) rec.energy -= d.energyCost();
		cooldowns.computeIfAbsent(caster.getUUID(), k -> new HashMap<>()).put(id, now + d.cooldownTicks());
		return Result.ok(d.name());
	}

	public Result fuse(LivingEntity caster, PlayerRecord rec, String a, String b) {
		var pa = MarvelRuntime.presets().power(a).orElse(null);
		var pb = MarvelRuntime.presets().power(b).orElse(null);
		var check = PowerRules.validateFusion(rec, pa, pb, rules().destructivePowers);
		if (!check.ok()) return Result.fail(Outcome.INVALID, check.reason());
		if (!rules().unlimitedEnergy && rec.energy < check.energyCost()) return Result.fail(Outcome.NO_ENERGY, "Fusion needs " + fmt(check.energyCost()) + " energy");
		boolean x = execute(caster, rec, pa, check.strengthMultiplier());
		boolean y = execute(caster, rec, pb, check.strengthMultiplier());
		if (!x && !y) return Result.fail(Outcome.NO_TARGET, "Fusion found no target");
		if (!rules().unlimitedEnergy) rec.energy -= check.energyCost();
		ServerLevel l = (ServerLevel) caster.level();
		Fx.sphere(l, caster.getEyePosition(), 1.4, 0xFFFFFF, 60, 0);
		Fx.sound(l, caster.position(), SoundEvents.BEACON_ACTIVATE, 1, 1.6f);
		return Result.ok("Fused " + pa.name() + " + " + pb.name());
	}

	private Result toggle(LivingEntity caster, PlayerRecord rec, PowerDef d) {
		ServerLevel l = (ServerLevel) caster.level();
		if (rec.activeToggles.remove(d.id())) {
			clearToggle(caster, d.id());
			return Result.ok(d.name() + " off");
		}
		if (!rules().unlimitedEnergy && rec.energy < d.energyCost()) return Result.fail(Outcome.NO_ENERGY, "Not enough energy for " + d.name());
		if (!rules().unlimitedEnergy) rec.energy -= d.energyCost();
		rec.activeToggles.add(d.id());
		if (d.id().equals("gamma_transformation")) {
			Fx.shockwave(l, caster.position(), 6, 0x7CFF4F);
			Fx.burst(l, Fx.dust(0x7CFF4F, 2f), caster.position().add(0, 1, 0), 80, 1.2, 0.1);
			Fx.sound(l, caster.position(), SoundEvents.RAVAGER_ROAR, 1.5f, 0.7f);
		} else {
			Fx.burst(l, ParticleTypes.SMOKE, caster.position().add(0, 1, 0), 30, 0.4, 0.02);
		}
		return Result.ok(d.name() + " on");
	}

	private void clearToggle(LivingEntity e, String id) {
		if (id.equals("gamma_transformation")) {
			for (var a : List.of(Attributes.SCALE, Attributes.ATTACK_DAMAGE, Attributes.MAX_HEALTH, Attributes.KNOCKBACK_RESISTANCE)) remove(e, a, "gamma");
			if (e.getHealth() > e.getMaxHealth()) e.setHealth(e.getMaxHealth());
		}
		if (id.equals("invisibility")) e.removeEffect(MobEffects.INVISIBILITY);
	}

	// ---------------------------------------------------------------- active implementations

	private boolean execute(LivingEntity c, PlayerRecord rec, PowerDef d, double mul) {
		ServerLevel l = (ServerLevel) c.level();
		Vec3 eye = c.getEyePosition();
		Vec3 look = c.getLookAngle();
		Vec3 hand = eye.add(look.scale(0.6)).add(0, -0.35, 0);
		double range = d.range() > 0 ? d.range() : 16;
		float dmg = (float) (d.damage() * mul);
		int color = energyColor(rec, 0x7FDBFF);
		Target t = target(c, range);
		switch (d.id()) {
			case "repulsor_blast" -> {
				Fx.beam(l, hand, t.point, 0xBFF4FF, 1.0f, 0.4);
				Fx.burst(l, ParticleTypes.END_ROD, hand, 6, 0.05, 0.05);
				Fx.sound(l, c.position(), SoundEvents.FIRECHARGE_USE, 0.8f, 1.8f);
				if (t.entity != null) { hurt(c, t.entity, dmg); push(t.entity, look, 0.8); }
				Fx.burst(l, net.minecraft.core.particles.ColorParticleOption.create(ParticleTypes.FLASH, 1f, 1f, 1f), t.point, 1, 0, 0);
				return true;
			}
			case "unibeam" -> {
				Vec3 chest = c.position().add(0, c.getBbHeight() * 0.65, 0);
				Vec3 end = chest.add(look.scale(range));
				BlockHitResult bh = l.clip(new ClipContext(chest, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, c));
				Vec3 stop = bh.getType() == HitResult.Type.MISS ? end : bh.getLocation();
				Scheduler.repeat(0, 12, tick -> {
					Fx.beam(l, chest.add(c.getLookAngle().scale(0.4)), stop, 0xE8FFFF, 2.2f, 0.3);
					return c.isAlive();
				});
				Fx.sound(l, c.position(), SoundEvents.WARDEN_SONIC_BOOM, 1.2f, 1.4f);
				AABB sweep = new AABB(chest, stop).inflate(1.2);
				for (Entity e : l.getEntities(c, sweep, e -> e instanceof LivingEntity && e.isAlive())) {
					if (distanceToSegment(e.getBoundingBox().getCenter(), chest, stop) < 1.5) { hurt(c, e, dmg); push(e, look, 1.2); }
				}
				if (destructionAllowed(d) && bh.getType() == HitResult.Type.BLOCK) breakWeak(l, bh.getBlockPos(), 1, c);
				return true;
			}
			case "energy_shield" -> {
				c.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 300, (int) Math.min(4, 2 + mul), false, false, true));
				c.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 300, 1, false, false, true));
				Fx.sphere(l, c.position().add(0, 1, 0), 1.3, color, 70, 0);
				Fx.sound(l, c.position(), SoundEvents.BEACON_POWER_SELECT, 1, 1.4f);
				return true;
			}
			case "energy_pulse" -> {
				aoe(c, c.position(), range, dmg, 1.4);
				Fx.shockwave(l, c.position(), range, color);
				Fx.sound(l, c.position(), SoundEvents.GENERIC_EXPLODE.value(), 0.8f, 1.5f);
				return true;
			}
			case "lightning_manipulation" -> {
				Vec3 at = t.point;
				LightningBolt bolt = net.minecraft.world.entity.EntityTypes.LIGHTNING_BOLT.create(l, EntitySpawnReason.TRIGGERED);
				if (bolt == null) return false;
				bolt.snapTo(at.x, at.y, at.z);
				if (c instanceof ServerPlayer sp) bolt.setCause(sp);
				bolt.setVisualOnly(!destructionAllowed(d));
				l.addFreshEntity(bolt);
				if (!destructionAllowed(d)) { for (Entity e : near(c, at, 3)) hurt(c, e, dmg); }
				Fx.beam(l, hand, at, 0x9AD7FF, 0.8f, 0.5);
				Fx.burst(l, ParticleTypes.ELECTRIC_SPARK, at, 40, 1, 0.3);
				return true;
			}
			case "fire_manipulation" -> {
				Fx.beam(l, hand, t.point, 0xFF7A1A, 1.2f, 0.4);
				Fx.burst(l, ParticleTypes.FLAME, t.point, 40, 0.6, 0.05);
				Fx.sound(l, t.point, SoundEvents.BLAZE_SHOOT.value(), 1, 1);
				for (Entity e : near(c, t.point, 2.5)) { e.igniteForSeconds((float) (4 * mul)); hurt(c, e, dmg); }
				if (destructionAllowed(d) && t.block != null) {
					BlockPos above = t.block.relative(t.face);
					if (l.getBlockState(above).isAir()) l.setBlockAndUpdate(above, Blocks.FIRE.defaultBlockState());
				}
				return true;
			}
			case "ice_manipulation" -> {
				Fx.beam(l, hand, t.point, 0xBDF3FF, 1.2f, 0.4);
				Fx.burst(l, ParticleTypes.SNOWFLAKE, t.point, 60, 1.2, 0.02);
				Fx.sound(l, t.point, SoundEvents.AMETHYST_BLOCK_CHIME, 1, 1.6f);
				for (Entity e : near(c, t.point, 3)) {
					e.setTicksFrozen(300);
					if (e instanceof LivingEntity le) le.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 120, 3));
					hurt(c, e, dmg);
				}
				freezeWater(l, BlockPos.containing(t.point), 4);
				return true;
			}
			case "water_manipulation" -> {
				BlockPos center = BlockPos.containing(t.point);
				int extinguished = 0;
				for (BlockPos p : BlockPos.betweenClosed(center.offset(-5, -3, -5), center.offset(5, 3, 5))) {
					if (l.getBlockState(p).is(Blocks.FIRE)) { l.removeBlock(p, false); extinguished++; }
				}
				c.clearFire();
				for (Entity e : l.getEntities(c, c.getBoundingBox().expandTowards(look.scale(range)).inflate(2), e -> e instanceof LivingEntity)) {
					e.clearFire(); push(e, look, 1.6 * mul);
				}
				Fx.beam(l, hand, t.point, 0x3F76E4, 1.6f, 0.3);
				Fx.burst(l, ParticleTypes.SPLASH, t.point, 80, 1.5, 0.3);
				Fx.sound(l, c.position(), SoundEvents.PLAYER_SPLASH_HIGH_SPEED, 1, 1);
				return true;
			}
			case "wind_manipulation" -> {
				if (c.getXRot() > 60) {
					c.setDeltaMovement(c.getDeltaMovement().add(0, 1.4 * mul, 0));
					c.needsSync = true;
					c.resetFallDistance();
					Fx.ring(l, c.position(), 1.5, 0xE0E0E0, 24);
				} else {
					for (Entity e : l.getEntities(c, c.getBoundingBox().inflate(range), e -> e instanceof LivingEntity)) {
						Vec3 to = e.position().subtract(c.position());
						if (to.normalize().dot(look) > 0.6) { push(e, look, 2.0 * mul); hurt(c, e, dmg); }
					}
				}
				Fx.burst(l, ParticleTypes.GUST, c.position().add(look.scale(2)).add(0, 1, 0), 6, 1, 0);
				Fx.sound(l, c.position(), SoundEvents.BREEZE_SHOOT, 1, 1);
				return true;
			}
			case "chaos_magic" -> { chaosSphere(c, look, range, dmg); return true; }
			case "telekinesis" -> {
				if (t.entity == null) return false;
				Vec3 hold = eye.add(look.scale(3)).add(0, 0.5, 0);
				Entity target = t.entity;
				Scheduler.repeat(0, 30, tick -> {
					if (!target.isAlive()) return false;
					Vec3 v = hold.subtract(target.position()).scale(0.25);
					target.setDeltaMovement(v);
					target.needsSync = true;
					target.resetFallDistance();
					Fx.beam(l, c.getEyePosition().add(c.getLookAngle().scale(0.6)), target.position().add(0, target.getBbHeight() / 2, 0), 0xB07CFF, 0.7f, 0.6);
					return true;
				});
				Fx.sound(l, c.position(), SoundEvents.EVOKER_CAST_SPELL, 1, 1.4f);
				return true;
			}
			case "mystic_shield" -> {
				c.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 200, 2, false, false, true));
				Scheduler.repeat(0, 200, tick -> {
					if (!c.isAlive()) return false;
					if (tick % 4 == 0) Fx.sphere(l, c.position().add(0, 1, 0), 1.6, 0x39FF6A, 26, tick);
					for (Entity e : l.getEntities(c, c.getBoundingBox().inflate(4), e -> e instanceof Projectile)) {
						Projectile p = (Projectile) e;
						if (p.getOwner() == c) continue;
						p.setDeltaMovement(p.getDeltaMovement().scale(-1));
						p.setOwner(c);
						p.needsSync = true;
						Fx.burst(l, ParticleTypes.ENCHANTED_HIT, p.position(), 8, 0.2, 0.1);
					}
					return true;
				});
				Fx.sound(l, c.position(), SoundEvents.ILLUSIONER_CAST_SPELL, 1, 1);
				return true;
			}
			case "life_force_absorption" -> {
				if (t.entity == null || !(t.entity instanceof LivingEntity victim)) return false;
				float before = victim.getHealth();
				hurt(c, victim, dmg);
				float drained = Math.max(0, before - victim.getHealth());
				c.heal(Math.max(2, drained));
				Scheduler.repeat(0, 10, tick -> {
					Fx.beam(l, victim.position().add(0, 1, 0), c.position().add(0, 1, 0), 0xC21E56, 0.9f, 0.5);
					return true;
				});
				Fx.sound(l, c.position(), SoundEvents.WARDEN_HEARTBEAT, 1.5f, 1.2f);
				return true;
			}
			case "reality_pulse" -> {
				Fx.shockwave(l, c.position(), range, 0xFFFFFF);
				Fx.shockwave(l, c.position(), range * 0.6, 0x39FF6A);
				Fx.burst(l, ParticleTypes.REVERSE_PORTAL, c.position().add(0, 1, 0), 200, range / 3, 0.4);
				Fx.sound(l, c.position(), SoundEvents.END_PORTAL_SPAWN, 0.8f, 1.6f);
				for (Entity e : near(c, c.position(), range)) {
					hurt(c, e, dmg);
					if (e instanceof LivingEntity le) le.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 40, 1));
				}
				if (destructionAllowed(d)) transmute(l, c.blockPosition().below(), 4);
				return true;
			}
			case "teleportation" -> {
				if (t.block == null) return false;
				BlockPos dest = t.block.relative(t.face);
				if (!l.getBlockState(dest).isAir() || !l.getBlockState(dest.above()).isAir()) dest = t.block.above();
				if (!l.getBlockState(dest).isAir() || !l.getBlockState(dest.above()).isAir()) return false;
				Fx.burst(l, ParticleTypes.PORTAL, c.position().add(0, 1, 0), 60, 0.5, 0.5);
				Fx.sound(l, c.position(), SoundEvents.ENDERMAN_TELEPORT, 1, 1);
				if (c instanceof ServerPlayer sp) sp.teleportTo(dest.getX() + 0.5, dest.getY(), dest.getZ() + 0.5);
				else c.teleportTo(dest.getX() + 0.5, dest.getY(), dest.getZ() + 0.5);
				c.resetFallDistance();
				Fx.burst(l, ParticleTypes.REVERSE_PORTAL, c.position().add(0, 1, 0), 60, 0.5, 0.5);
				return true;
			}
			default -> { return false; }
		}
	}

	private void chaosSphere(LivingEntity c, Vec3 dir, double range, float dmg) {
		ServerLevel l = (ServerLevel) c.level();
		Vec3 start = c.getEyePosition().add(dir.scale(1.0));
		final Vec3[] pos = {start};
		Fx.burst(l, Fx.dust(0xFF2A2A, 1.5f), c.getEyePosition().add(dir.scale(0.6)).add(0, -0.4, 0), 25, 0.25, 0.02);
		Fx.sound(l, c.position(), SoundEvents.EVOKER_CAST_SPELL, 1, 0.6f);
		Scheduler.repeat(0, (int) (range / 1.6) + 1, tick -> {
			Vec3 next = pos[0].add(dir.scale(1.6));
			BlockHitResult bh = l.clip(new ClipContext(pos[0], next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, c));
			EntityHitResult eh = ProjectileUtil.getEntityHitResult(c, pos[0], next, new AABB(pos[0], next).inflate(0.8),
					e -> e instanceof LivingEntity && e != c && e.isAlive(), 4);
			Fx.sphere(l, pos[0], 0.45, 0xFF2A2A, 20, tick);
			Fx.burst(l, Fx.dust(0x8B0000, 0.8f), pos[0], 6, 0.2, 0.01);
			Vec3 impact = eh != null ? eh.getLocation() : bh.getType() != HitResult.Type.MISS ? bh.getLocation() : null;
			if (impact == null && tick >= (int) (range / 1.6)) impact = next;
			if (impact != null) {
				aoe(c, impact, 3.0, dmg, 0.9);
				Fx.shockwave(l, impact, 4, 0xFF2A2A);
				Fx.burst(l, net.minecraft.core.particles.ColorParticleOption.create(ParticleTypes.FLASH, 1f, 1f, 1f), impact, 1, 0, 0);
				Fx.sound(l, impact, SoundEvents.GENERIC_EXPLODE.value(), 0.7f, 1.3f);
				return false;
			}
			pos[0] = next;
			return true;
		});
	}

	// ---------------------------------------------------------------- passives (called every 10 ticks)

	public void tickPassives(LivingEntity e, PlayerRecord rec, long time) {
		UniverseState.Rules r = rules();
		energy(e, rec, 0.5 * (1 + (rec.powerEnabled("energy_absorption") ? 1 : 0)));
		modifier(e, Attributes.ATTACK_DAMAGE, "super_strength", rec.powerEnabled("super_strength"), 4.0 * level(rec, "super_strength"), AttributeModifier.Operation.ADD_VALUE);
		modifier(e, Attributes.BLOCK_BREAK_SPEED, "super_strength", rec.powerEnabled("super_strength"), 0.5 * level(rec, "super_strength"), AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
		modifier(e, Attributes.MOVEMENT_SPEED, "super_speed", rec.powerEnabled("super_speed"), 0.4 * level(rec, "super_speed"), AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
		modifier(e, Attributes.JUMP_STRENGTH, "super_jump", rec.powerEnabled("super_jump"), 0.25 * level(rec, "super_jump"), AttributeModifier.Operation.ADD_VALUE);
		modifier(e, Attributes.SAFE_FALL_DISTANCE, "super_jump", rec.powerEnabled("super_jump"), 20, AttributeModifier.Operation.ADD_VALUE);
		boolean dur = rec.powerEnabled("superhuman_durability");
		modifier(e, Attributes.ARMOR, "durability", dur, 8, AttributeModifier.Operation.ADD_VALUE);
		modifier(e, Attributes.ARMOR_TOUGHNESS, "durability", dur, 4, AttributeModifier.Operation.ADD_VALUE);
		modifier(e, Attributes.KNOCKBACK_RESISTANCE, "durability", dur, 0.5, AttributeModifier.Operation.ADD_VALUE);
		if (rec.powerEnabled("regeneration") && time % 40 == 0 && e.getHealth() < e.getMaxHealth()) e.heal(2f * level(rec, "regeneration") / 2f);
		if (rec.powerEnabled("water_breathing")) refresh(e, MobEffects.WATER_BREATHING, 0);
		if (rec.powerEnabled("energy_absorption")) refresh(e, MobEffects.RESISTANCE, 0);
		// Toggles
		boolean gamma = rec.activeToggles.contains("gamma_transformation") && rec.powerEnabled("gamma_transformation");
		modifier(e, Attributes.SCALE, "gamma", gamma, 0.8, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
		modifier(e, Attributes.ATTACK_DAMAGE, "gamma", gamma, 10, AttributeModifier.Operation.ADD_VALUE);
		modifier(e, Attributes.MAX_HEALTH, "gamma", gamma, 20, AttributeModifier.Operation.ADD_VALUE);
		modifier(e, Attributes.KNOCKBACK_RESISTANCE, "gamma", gamma, 0.8, AttributeModifier.Operation.ADD_VALUE);
		if (gamma && !r.unlimitedEnergy) { rec.energy -= 1.0; if (rec.energy <= 0) { rec.activeToggles.remove("gamma_transformation"); clearToggle(e, "gamma_transformation"); } }
		if (rec.activeToggles.contains("invisibility") && rec.powerEnabled("invisibility")) refresh(e, MobEffects.INVISIBILITY, 0);
		// EffectDNA: permanently unlocked potion effects
		for (String eff : rec.activeEffects) {
			Integer lvl = rec.unlockedEffects.get(eff);
			if (lvl == null) continue;
			effectHolder(eff).ifPresent(h -> refresh(e, h, Math.max(0, lvl - 1)));
		}
		if (e instanceof ServerPlayer p) playerPassives(p, rec, r, time);
	}

	private void playerPassives(ServerPlayer p, PlayerRecord rec, UniverseState.Rules r, long time) {
		boolean flightPower = rec.powerEnabled("superhuman_flight") || rec.powerEnabled("cosmic_flight") || rec.powerEnabled("magical_flight");
		boolean wantsFlight = flightPower || r.unlimitedFlight;
		boolean changed = false;
		if (!p.isCreative() && !p.isSpectator()) {
			if (wantsFlight != p.getAbilities().mayfly) {
				p.getAbilities().mayfly = wantsFlight;
				if (!wantsFlight) p.getAbilities().flying = false;
				changed = true;
			}
			boolean inv = r.invulnerable;
			if (p.getAbilities().invulnerable != inv) { p.getAbilities().invulnerable = inv; changed = true; }
		}
		float speed = rec.powerEnabled("cosmic_flight") ? 0.15f : rec.powerEnabled("magical_flight") ? 0.1f : 0.05f;
		if (Math.abs(p.getAbilities().getFlyingSpeed() - speed) > 1e-4) { p.getAbilities().setFlyingSpeed(speed); changed = true; }
		if (changed) p.onUpdateAbilities();
		if (p.getAbilities().flying) {
			ServerLevel l = p.level();
			if (rec.powerEnabled("magical_flight")) Fx.burst(l, Fx.dust(0x39FF6A, 1f), p.position(), 4, 0.3, 0.01);
			else if (rec.powerEnabled("cosmic_flight")) Fx.burst(l, Fx.dust(0xFFFFFF, 1.2f), p.position(), 4, 0.25, 0.01);
			else Fx.burst(l, ParticleTypes.FLAME, p.position(), 2, 0.1, 0.01);
		}
		if (rec.powerEnabled("water_walking") && !p.isShiftKeyDown()) walkOnWater(p);
	}

	private void walkOnWater(ServerPlayer p) {
		ServerLevel l = p.level();
		BlockPos feet = p.blockPosition();
		for (BlockPos q : BlockPos.betweenClosed(feet.offset(-2, -1, -2), feet.offset(2, -1, 2))) {
			BlockState s = l.getBlockState(q);
			if (s.getFluidState().is(Fluids.WATER) && s.getFluidState().isSource() && l.getBlockState(q.above()).isAir()) {
				l.setBlockAndUpdate(q, Blocks.FROSTED_ICE.defaultBlockState());
				l.scheduleTick(q.immutable(), Blocks.FROSTED_ICE, 60 + l.getRandom().nextInt(40));
			}
		}
	}

	private void energy(LivingEntity e, PlayerRecord rec, double regen) {
		rec.energy = Math.min(MAX_ENERGY, rec.energy + regen);
		if (rules().unlimitedEnergy) rec.energy = MAX_ENERGY;
	}

	/** Energy Absorption: converts half the damage taken into energy. */
	public void onDamaged(PlayerRecord rec, float amount) {
		if (rec.powerEnabled("energy_absorption")) rec.energy = Math.min(MAX_ENERGY, rec.energy + amount * 0.5 * 5);
	}

	/** Immortality: cancels a death once per 60 s. Returns true if the death was prevented. */
	public boolean tryPreventDeath(LivingEntity e, PlayerRecord rec) {
		if (!rec.powerEnabled("immortality")) return false;
		long now = e.level().getGameTime();
		if (now < immortalityReady.getOrDefault(e.getUUID(), 0L)) return false;
		immortalityReady.put(e.getUUID(), now + 1200);
		e.setHealth(e.getMaxHealth());
		e.removeEffect(MobEffects.WITHER);
		e.removeEffect(MobEffects.POISON);
		e.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 2));
		e.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 200, 3));
		ServerLevel l = (ServerLevel) e.level();
		Fx.burst(l, ParticleTypes.TOTEM_OF_UNDYING, e.position().add(0, 1, 0), 120, 0.6, 0.5);
		Fx.shockwave(l, e.position(), 5, 0xFFD54F);
		Fx.sound(l, e.position(), SoundEvents.TOTEM_USE, 1, 1);
		return true;
	}

	// ---------------------------------------------------------------- helpers

	private record Target(Vec3 point, Entity entity, BlockPos block, net.minecraft.core.Direction face) {}

	private Target target(LivingEntity c, double range) {
		Vec3 eye = c.getEyePosition();
		Vec3 end = eye.add(c.getLookAngle().scale(range));
		BlockHitResult bh = c.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, c));
		Vec3 limit = bh.getType() == HitResult.Type.MISS ? end : bh.getLocation();
		EntityHitResult eh = ProjectileUtil.getEntityHitResult(c, eye, limit, c.getBoundingBox().expandTowards(limit.subtract(eye)).inflate(1),
				e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && e != c, range * range);
		if (eh != null) return new Target(eh.getLocation(), eh.getEntity(), null, null);
		if (bh.getType() == HitResult.Type.BLOCK) return new Target(bh.getLocation(), null, bh.getBlockPos(), bh.getDirection());
		return new Target(end, null, null, null);
	}

	private List<Entity> near(LivingEntity c, Vec3 at, double r) {
		return c.level().getEntities(c, new AABB(at, at).inflate(r), e -> e instanceof LivingEntity && e.isAlive() && e.position().distanceTo(at) <= r + 1 && !isAlly(c, e));
	}

	/** Powers never hurt the caster's tamed pets, and AI allies only hurt hostiles unless provoked. */
	private boolean isAlly(LivingEntity c, Entity e) {
		if (e instanceof OwnableEntity o && o.getOwner() == c) return true;
		return MarvelRuntime.isAlly(c, e);
	}

	private void aoe(LivingEntity c, Vec3 at, double r, float dmg, double knock) {
		for (Entity e : near(c, at, r)) {
			hurt(c, e, dmg);
			push(e, e.position().subtract(at).normalize().add(0, 0.4, 0), knock);
		}
	}

	private void hurt(LivingEntity c, Entity e, float dmg) {
		if (dmg <= 0 || isAlly(c, e)) return;
		e.hurtServer((ServerLevel) c.level(), c.level().damageSources().indirectMagic(c, c), dmg);
	}

	private static void push(Entity e, Vec3 dir, double strength) {
		e.push(dir.x * strength, Math.max(0.2, dir.y * strength), dir.z * strength);
		e.needsSync = true;
	}

	private boolean destructionAllowed(PowerDef d) { return d.destructive() && rules().destructivePowers; }

	private static void breakWeak(ServerLevel l, BlockPos c, int r, Entity by) {
		for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -r, -r), c.offset(r, r, r))) {
			BlockState s = l.getBlockState(p);
			float h = s.getDestroySpeed(l, p);
			if (!s.isAir() && h >= 0 && h < 3 && s.getBlock() != Blocks.BEDROCK) l.destroyBlock(p, true, by);
		}
	}

	private static void freezeWater(ServerLevel l, BlockPos c, int r) {
		for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -2, -r), c.offset(r, 1, r))) {
			BlockState s = l.getBlockState(p);
			if (s.getFluidState().is(Fluids.WATER) && s.getFluidState().isSource()) l.setBlockAndUpdate(p, Blocks.ICE.defaultBlockState());
		}
	}

	private static void transmute(ServerLevel l, BlockPos c, int r) {
		for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -1, -r), c.offset(r, 0, r))) {
			BlockState s = l.getBlockState(p);
			if (s.is(Blocks.STONE) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.DEEPSLATE) || s.is(Blocks.ANDESITE) || s.is(Blocks.DIORITE) || s.is(Blocks.GRANITE))
				l.setBlockAndUpdate(p, (p.getX() + p.getZ()) % 3 == 0 ? Blocks.EMERALD_BLOCK.defaultBlockState() : Blocks.CALCITE.defaultBlockState());
		}
	}

	private static double distanceToSegment(Vec3 p, Vec3 a, Vec3 b) {
		Vec3 ab = b.subtract(a);
		double t = Math.max(0, Math.min(1, p.subtract(a).dot(ab) / Math.max(1e-6, ab.lengthSqr())));
		return p.distanceTo(a.add(ab.scale(t)));
	}

	private static Identifier modId(String key) { return MarvelRuntime.id("power/" + key); }

	private static void modifier(LivingEntity e, Holder<Attribute> attr, String key, boolean on, double amount, AttributeModifier.Operation op) {
		AttributeInstance inst = e.getAttribute(attr);
		if (inst == null) return;
		Identifier id = modId(key);
		if (on) {
			AttributeModifier existing = inst.getModifier(id);
			if (existing == null || existing.amount() != amount) inst.addOrUpdateTransientModifier(new AttributeModifier(id, amount, op));
		} else if (inst.hasModifier(id)) inst.removeModifier(id);
	}

	private static void remove(LivingEntity e, Holder<Attribute> attr, String key) {
		AttributeInstance inst = e.getAttribute(attr);
		if (inst != null) inst.removeModifier(modId(key));
	}

	private static void refresh(LivingEntity e, Holder<MobEffect> effect, int amp) {
		MobEffectInstance cur = e.getEffect(effect);
		if (cur == null || cur.getDuration() < 260 || cur.getAmplifier() != amp)
			e.addEffect(new MobEffectInstance(effect, 400, amp, true, false, true));
	}

	public static Optional<Holder<MobEffect>> effectHolder(String id) {
		return switch (id) {
			case "strength" -> Optional.of(MobEffects.STRENGTH);
			case "speed" -> Optional.of(MobEffects.SPEED);
			case "resistance" -> Optional.of(MobEffects.RESISTANCE);
			case "regeneration" -> Optional.of(MobEffects.REGENERATION);
			case "fire_resistance" -> Optional.of(MobEffects.FIRE_RESISTANCE);
			case "water_breathing" -> Optional.of(MobEffects.WATER_BREATHING);
			case "night_vision" -> Optional.of(MobEffects.NIGHT_VISION);
			case "invisibility" -> Optional.of(MobEffects.INVISIBILITY);
			case "jump_boost" -> Optional.of(MobEffects.JUMP_BOOST);
			case "slow_falling" -> Optional.of(MobEffects.SLOW_FALLING);
			case "haste" -> Optional.of(MobEffects.HASTE);
			case "absorption" -> Optional.of(MobEffects.ABSORPTION);
			case "luck" -> Optional.of(MobEffects.LUCK);
			default -> Optional.empty();
		};
	}

	public long cooldownRemaining(LivingEntity e, String id) {
		long ready = cooldowns.getOrDefault(e.getUUID(), Map.of()).getOrDefault(id, 0L);
		return Math.max(0, ready - e.level().getGameTime());
	}

	public static String fmt(double v) { return v == Math.floor(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v); }

	public static Component msg(String s, int rgb) { return Component.literal(s).withColor(rgb); }
}

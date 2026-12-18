package com.zmftechnologies.marvelai.economy;

import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.engines.economy.CoreLedger;
import com.zmftechnologies.marvelai.engines.economy.Economy;
import com.zmftechnologies.marvelai.engines.economy.XpMath;
import com.zmftechnologies.marvelai.engines.universe.PlayerRecord;
import com.zmftechnologies.marvelai.power.PowerService;
import com.zmftechnologies.marvelai.util.Fx;
import com.zmftechnologies.marvelai.util.Scheduler;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * ZMF SacrificeDNA V1 + ExperienceDNA V1. Every transaction first removes the real items or XP from the
 * integrated-world player, then credits the exact Core amount; nothing is credited if removal fails.
 */
public final class CoreEconomyService {
	private final Economy economy;

	public CoreEconomyService(Economy economy) { this.economy = economy; }

	public Economy economy() { return economy; }

	private Economy.Mode mode() { return Economy.Mode.parse(MarvelRuntime.universe().state().mode); }

	public record Sacrifice(Map<String, Integer> removed, double cores) {}

	/**
	 * Sacrifices items. {@code filterId} limits to one item id (null = the held stack's id; "all" = every
	 * sacrificable item). {@code maxCount} caps the number removed (-1 = no cap).
	 */
	public Sacrifice sacrifice(ServerPlayer p, PlayerRecord rec, String filterId, int maxCount) {
		Inventory inv = p.getInventory();
		String held = BuiltInRegistries.ITEM.getKey(p.getMainHandItem().getItem()).toString();
		String filter = filterId == null ? held : filterId;
		Map<String, Integer> removed = new LinkedHashMap<>();
		double total = 0;
		int budget = maxCount < 0 ? Integer.MAX_VALUE : maxCount;
		// Phase 1: plan against a snapshot; Phase 2: remove; Phase 3: credit. Single server thread => atomic.
		List<int[]> plan = new ArrayList<>();
		for (int slot = 0; slot < inv.getContainerSize() && budget > 0; slot++) {
			ItemStack s = inv.getItem(slot);
			if (s.isEmpty()) continue;
			String id = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
			if (!economy.isSacrificable(id)) continue;
			if (!"all".equals(filter) && !id.equals(filter)) continue;
			int take = Math.min(budget, s.getCount());
			plan.add(new int[]{slot, take});
			budget -= take;
		}
		for (int[] step : plan) {
			ItemStack s = inv.getItem(step[0]);
			String id = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
			ItemStack taken = inv.removeItem(step[0], step[1]);
			if (taken.getCount() != step[1]) {           // should never happen on the server thread; restore and abort
				inv.add(taken);
				return new Sacrifice(Map.of(), 0);
			}
			removed.merge(id, step[1], Integer::sum);
			total += economy.sacrificeValue(id, step[1], mode());
		}
		if (total <= 0) return new Sacrifice(Map.of(), 0);
		CoreLedger l = rec.ledger();
		l.credit(total);
		rec.store(l);
		rec.log("sacrifice " + removed + " -> +" + PowerService.fmt(total) + " cores");
		inv.setChanged();
		MarvelRuntime.universe().record("sacrifice", p.getName().getString(),
				"Sacrificed " + describe(removed) + " for " + PowerService.fmt(total) + " Power Cores");
		cinematic(p, removed, total);
		return new Sacrifice(removed, total);
	}

	private void cinematic(ServerPlayer p, Map<String, Integer> removed, double cores) {
		ServerLevel l = p.level();
		Vec3 c = p.position().add(p.getLookAngle().multiply(2, 0, 2)).add(0, 1.6, 0);
		List<ItemStack> visuals = removed.keySet().stream()
				.map(id -> new ItemStack(BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(id)))).toList();
		boolean full = MarvelRuntime.universe().state().rules.cinematics;
		int len = full ? 50 : 10;
		Scheduler.repeat(0, len, t -> {
			double phase = t / (double) len;
			if (phase < 0.6) {                    // items float, orbit and dissolve inside magical energy
				for (int i = 0; i < visuals.size(); i++) {
					double a = t * 0.3 + i * Math.PI * 2 / visuals.size();
					double r = 1.2 * (1 - phase);
					Vec3 at = c.add(Math.cos(a) * r, Math.sin(t * 0.2) * 0.3, Math.sin(a) * r);
					Fx.burst(l, new ItemParticleOption(ParticleTypes.ITEM, visuals.get(i).getItem()), at, 4, 0.05, 0.02);
				}
				Fx.sphere(l, c, 1.3 * (1 - phase), 0x39FF6A, 16, t);
			} else {                               // particles merge into a luminous Power Core
				Fx.sphere(l, c, 0.35, 0xFFE07A, 24, t);
				Fx.burst(l, ParticleTypes.END_ROD, c, 3, 0.1, 0.02);
			}
			if (t == len - 1) {
				Fx.burst(l, net.minecraft.core.particles.ColorParticleOption.create(ParticleTypes.FLASH, 1f, 1f, 1f), c, 1, 0, 0);
				Fx.sound(l, c, SoundEvents.BEACON_ACTIVATE, 1, 1.8f);
				Fx.sound(l, c, SoundEvents.AMETHYST_BLOCK_CHIME, 1.5f, 0.8f);
				p.sendSystemMessage(Component.literal("+" + PowerService.fmt(cores) + " Power Cores").withColor(0xFFE07A), true);
			}
			return p.isAlive();
		});
	}

	/** Total XP points the player holds right now (exact vanilla arithmetic). */
	public static long heldXp(ServerPlayer p) { return XpMath.totalPoints(p.experienceLevel, p.experienceProgress); }

	/** Converts XP points into Power Cores. Returns the cores awarded (0 if nothing convertible). */
	public double convertXp(ServerPlayer p, PlayerRecord rec, long reservePoints, int percent, boolean quiet) {
		long held = heldXp(p);
		var plan = economy.planXp(held, reservePoints, percent, mode());
		if (plan.pointsUsed() <= 0) return 0;
		p.giveExperiencePoints((int) -plan.pointsUsed());
		long after = heldXp(p);
		long actuallyRemoved = held - after;
		if (Math.abs(actuallyRemoved - plan.pointsUsed()) > 1) {   // rounding guard: refund and abort
			p.giveExperiencePoints((int) actuallyRemoved);
			MarvelRuntime.LOG.warn("XP Reactor aborted: expected to remove {} but removed {}", plan.pointsUsed(), actuallyRemoved);
			return 0;
		}
		CoreLedger l = rec.ledger();
		l.credit(plan.cores());
		rec.store(l);
		rec.log("xp " + plan.pointsUsed() + " points -> +" + PowerService.fmt(plan.cores()) + " cores");
		if (!quiet) {
			ServerLevel lvl = p.level();
			Fx.burst(lvl, ParticleTypes.HAPPY_VILLAGER, p.position().add(0, 1, 0), 20, 0.6, 0.1);
			Fx.sphere(lvl, p.position().add(0, 1.2, 0), 0.8, 0x7CFF4F, 40, 0);
			Fx.sound(lvl, p.position(), SoundEvents.PLAYER_LEVELUP, 0.6f, 1.5f);
			p.sendSystemMessage(Component.literal("XP Reactor: " + plan.pointsUsed() + " XP -> +" + PowerService.fmt(plan.cores()) + " Power Cores").withColor(0x7CFF4F), true);
			MarvelRuntime.universe().record("xp", p.getName().getString(), "Converted " + plan.pointsUsed() + " XP into " + PowerService.fmt(plan.cores()) + " Power Cores");
		}
		return plan.cores();
	}

	private static String describe(Map<String, Integer> m) {
		StringJoiner j = new StringJoiner(", ");
		m.forEach((k, v) -> j.add(v + " " + k.replace("minecraft:", "").replace('_', ' ')));
		return j.toString();
	}
}

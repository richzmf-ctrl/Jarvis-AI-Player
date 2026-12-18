package com.zmftechnologies.marvelai.engines.brain;

import java.util.EnumMap;
import java.util.Map;

import static com.zmftechnologies.marvelai.engines.brain.Personality.m;

/**
 * ZMF BrainDNA V1 / InstinctDNA V1 — utility-based objective selection. Survival instincts dominate,
 * then progression, then social and ambition-driven goals; personality scales every score and the
 * strategy memory discounts objectives that keep failing.
 */
public final class UtilityBrain {
	private final Personality p;
	private final StrategyMemory memory;

	public UtilityBrain(Personality p, StrategyMemory memory) {
		this.p = p;
		this.memory = memory;
	}

	public Map<Objective, Double> score(Snapshot s) {
		Map<Objective, Double> u = new EnumMap<>(Objective.class);
		// Instincts
		u.put(Objective.RETREAT_HEAL, s.healthRatio() < 0.35f && s.hostileNear() ? 95 * m(p.cautiousness()) : 0);
		u.put(Objective.DEFEND, s.hostileNear() ? (s.hostileDistance() < 6 ? 90 : 60) * m(p.courage()) * (s.healthRatio() < 0.35f ? 0.4 : 1) : 0);
		u.put(Objective.PROTECT_ALLY, s.allyInDanger() ? 75 * m(p.loyalty()) * m(p.courage()) : 0);
		double hunger = (20 - s.food()) / 20.0;
		u.put(Objective.SURVIVE_EAT, s.food() < 14 && s.edibleItems() > 0 ? 40 + 50 * hunger : 0);
		u.put(Objective.HUNT_FOOD, s.edibleItems() < 3 ? (15 + 55 * hunger) * (s.animalsNear() > 0 ? 1.2 : 0.7) : 3);
		// Progression
		u.put(Objective.GATHER_WOOD, s.logs() + s.planks() / 4 < 6 ? 45.0 : (s.logs() < 16 ? 18.0 : 4.0));
		u.put(Objective.CRAFT_GEAR, canCraftUpgrade(s) ? 55.0 : 0.0);
		u.put(Objective.MINE_STONE, s.toolTier() >= 1 && s.cobblestone() < 32 ? 35 * m(p.patience()) : 2);
		u.put(Objective.MINE_ORE, s.toolTier() >= 2 ? (s.ironIngots() + s.rawIron() < 8 ? 38 : 14) * m(p.ambition()) : 0);
		u.put(Objective.SMELT, s.rawIron() > 0 && s.fuel() > 0 ? 42.0 : 0.0);
		u.put(Objective.BUILD_SHELTER, !s.hasShelter() && s.buildingBlocks() >= 40 ? (s.night() ? 70 : 40) * m(p.cautiousness()) : 0);
		u.put(Objective.BUILD_HEADQUARTERS, s.hasShelter() && !s.hasHeadquarters() && s.buildingBlocks() >= 64 && s.toolTier() >= 2
				? 30 * m(p.ambition()) * m(p.creativity()) : 0);
		// Social and ambition
		u.put(Objective.SOCIALIZE, s.friendsNearby() > 0 && s.ticksSinceSocial() > 2400 ? 20 * m(p.friendliness()) * m(p.cooperation()) : 0);
		u.put(Objective.EXPLORE, 12 * m(p.curiosity()) * m(p.independence()));
		u.put(Objective.PURSUE_POWER, s.cheapestLockedPowerCost() > 0 && s.cores() >= s.cheapestLockedPowerCost() ? 50 * m(p.ambition()) : 0);
		u.put(Objective.FOLLOW_ORDER, s.hasOrder() ? 85 * m(p.loyalty()) : 0);
		u.put(Objective.IDLE, 1.0);
		u.replaceAll((o, v) -> v * memory.confidence(o.name()));
		return u;
	}

	static boolean canCraftUpgrade(Snapshot s) {
		int wood = s.planks() + s.logs() * 4;
		if (s.toolTier() == 0) return wood >= 11;               // table + sticks + wooden pickaxe
		if (s.toolTier() == 1) return s.cobblestone() >= 3 && wood >= 2;
		if (s.toolTier() == 2) return s.ironIngots() >= 3 && wood >= 2;
		if (!s.hasSword() && wood >= 1 && s.cobblestone() >= 2) return true;
		if (!s.hasFurnace() && s.cobblestone() >= 8) return true;
		return false;
	}

	public Objective choose(Snapshot s) {
		Objective best = Objective.IDLE;
		double bestScore = -1;
		for (var e : score(s).entrySet()) {
			if (e.getValue() > bestScore) { bestScore = e.getValue(); best = e.getKey(); }
		}
		return best;
	}
}

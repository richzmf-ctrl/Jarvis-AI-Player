package com.zmftechnologies.marvelai.engines.power;

import com.zmftechnologies.marvelai.engines.data.PowerDef;
import com.zmftechnologies.marvelai.engines.economy.CoreLedger;
import com.zmftechnologies.marvelai.engines.universe.PlayerRecord;

import java.util.Collection;
import java.util.Optional;

/** ZMF PowerDNA V2 progression and ZMF Power Fusion validation. */
public final class PowerRules {
	private PowerRules() {}

	public enum UnlockResult { UNLOCKED, ALREADY_UNLOCKED, MISSING_PREREQUISITE, NOT_ENOUGH_CORES, UNKNOWN_POWER }

	/** Atomic: checks prerequisites and balance, spends cores and unlocks, or changes nothing. */
	public static UnlockResult unlock(PlayerRecord rec, PowerDef def, double costMultiplier) {
		if (def == null) return UnlockResult.UNKNOWN_POWER;
		if (rec.hasPower(def.id())) return UnlockResult.ALREADY_UNLOCKED;
		for (String req : def.unlockRequires()) if (!rec.hasPower(req)) return UnlockResult.MISSING_PREREQUISITE;
		CoreLedger l = rec.ledger();
		if (!l.trySpend(def.cost() * costMultiplier)) return UnlockResult.NOT_ENOUGH_CORES;
		rec.store(l);
		rec.unlockedPowers.add(def.id());
		rec.wheel.remove(def.id());
		if (def.isActive() && rec.wheel.size() < 8) rec.wheel.add(def.id());
		return UnlockResult.UNLOCKED;
	}

	/** God Emperor Mode: unlocks every implemented power without spending cores. Returns count added. */
	public static int unlockAll(PlayerRecord rec, Collection<PowerDef> all) {
		int n = 0;
		for (PowerDef d : all) {
			if (rec.unlockedPowers.add(d.id())) n++;
			if (d.isActive() && !rec.wheel.contains(d.id()) && rec.wheel.size() < 8) rec.wheel.add(d.id());
		}
		return n;
	}

	public record FusionCheck(boolean ok, String reason, double energyCost, double strengthMultiplier) {}

	/** Two distinct, unlocked, enabled active powers that are not themselves fusion can be fused. */
	public static FusionCheck validateFusion(PlayerRecord rec, PowerDef a, PowerDef b, boolean destructionAllowed) {
		if (!rec.powerEnabled("power_fusion")) return new FusionCheck(false, "Power Fusion is not unlocked", 0, 0);
		if (a == null || b == null) return new FusionCheck(false, "Unknown power", 0, 0);
		if (a.id().equals(b.id())) return new FusionCheck(false, "Choose two different powers", 0, 0);
		if (!a.isActive() || !b.isActive() || "fusion".equals(a.mode()) || "fusion".equals(b.mode()))
			return new FusionCheck(false, "Only active attack or shield powers can be fused", 0, 0);
		if (!rec.powerEnabled(a.id()) || !rec.powerEnabled(b.id())) return new FusionCheck(false, "Both powers must be unlocked and enabled", 0, 0);
		if ((a.destructive() || b.destructive()) && !destructionAllowed && a.destructive() && b.destructive())
			return new FusionCheck(false, "Fusing two destructive powers needs destructive powers enabled", 0, 0);
		return new FusionCheck(true, "", (a.energyCost() + b.energyCost()) * 0.9 + 30, 1.5);
	}

	public static Optional<PowerDef> cheapestLocked(PlayerRecord rec, Collection<PowerDef> all) {
		return all.stream().filter(d -> !rec.hasPower(d.id()))
				.filter(d -> d.unlockRequires().stream().allMatch(rec::hasPower))
				.min((x, y) -> Double.compare(x.cost(), y.cost()));
	}
}

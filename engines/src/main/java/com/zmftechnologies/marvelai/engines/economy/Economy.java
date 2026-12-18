package com.zmftechnologies.marvelai.engines.economy;

import com.zmftechnologies.marvelai.engines.data.Presets;

import java.util.LinkedHashMap;
import java.util.Map;

/** ZMF SacrificeDNA + ExperienceDNA + AscensionDNA conversion rules. All values configurable. */
public final class Economy {
	public enum Mode {
		SURVIVAL(1), ENHANCED(5), COSMIC(25), ASCENSION(100), GOD_EMPEROR(100);
		public final int multiplier;
		Mode(int m) { this.multiplier = m; }
		public static Mode parse(String s) {
			try { return valueOf(s.trim().toUpperCase().replace(' ', '_')); } catch (Exception e) { return SURVIVAL; }
		}
	}

	private final Map<String, Double> perItem = new LinkedHashMap<>();
	private int xpPointsPerUnit;
	private double coresPerXpUnit;

	public Economy(Presets presets) {
		perItem.putAll(presets.sacrificeValues());
		xpPointsPerUnit = presets.xpPointsPerUnit();
		coresPerXpUnit = presets.xpCoresPerUnit();
	}

	public Economy(Map<String, Double> perItem, int xpPointsPerUnit, double coresPerXpUnit) {
		this.perItem.putAll(perItem);
		this.xpPointsPerUnit = xpPointsPerUnit;
		this.coresPerXpUnit = coresPerXpUnit;
	}

	public Map<String, Double> table() { return perItem; }
	public void setItemValue(String id, double coresPerItem) { perItem.put(id, Math.max(0, coresPerItem)); }
	public double valueOf(String itemId) { return perItem.getOrDefault(itemId, 0.0); }
	public boolean isSacrificable(String itemId) { return valueOf(itemId) > 0; }

	/** Cores for sacrificing {@code count} of an item, including the ascension multiplier. */
	public double sacrificeValue(String itemId, int count, Mode mode) {
		return valueOf(itemId) * count * mode.multiplier;
	}

	/** Result of planning an XP conversion: how many points to remove and cores to award. */
	public record XpConversion(long pointsUsed, double cores) {}

	/**
	 * Plans converting XP. Only whole conversion units are used, never touching {@code reservePoints}.
	 * {@code percent} (0-100) limits the share of spendable XP converted.
	 */
	public XpConversion planXp(long heldPoints, long reservePoints, int percent, Mode mode) {
		long spendable = Math.max(0, heldPoints - Math.max(0, reservePoints));
		spendable = spendable * Math.max(0, Math.min(100, percent)) / 100;
		long units = spendable / xpPointsPerUnit;
		return new XpConversion(units * xpPointsPerUnit, units * coresPerXpUnit * mode.multiplier);
	}

	public int xpPointsPerUnit() { return xpPointsPerUnit; }
	public double coresPerXpUnit() { return coresPerXpUnit; }
	public void setXpRate(int points, double cores) { this.xpPointsPerUnit = Math.max(1, points); this.coresPerXpUnit = Math.max(0, cores); }
}

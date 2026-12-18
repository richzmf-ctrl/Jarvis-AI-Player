package com.zmftechnologies.marvelai.engines.economy;

/**
 * Power Core balance stored as integer core units (1e-8 core) so fractional Core Energy accumulates
 * exactly (no floating-point drift across thousands of sacrifices).
 */
public final class CoreLedger {
	public static final long SCALE = 100_000_000L;
	private long coreUnits;
	private long lifetimeEarned;

	public CoreLedger() {}
	public CoreLedger(long coreUnits, long lifetimeEarned) { this.coreUnits = coreUnits; this.lifetimeEarned = lifetimeEarned; }

	public static long toUnits(double cores) { return Math.round(cores * SCALE); }

	public double cores() { return coreUnits / (double) SCALE; }
	public long coreUnits() { return coreUnits; }
	public long lifetimeEarnedUnits() { return lifetimeEarned; }

	public void credit(double cores) {
		if (cores < 0 || Double.isNaN(cores) || Double.isInfinite(cores)) throw new IllegalArgumentException("bad credit " + cores);
		long m = toUnits(cores);
		coreUnits = Math.addExact(coreUnits, m);
		lifetimeEarned = Math.addExact(lifetimeEarned, m);
	}

	/** Atomically spends cores; returns false (and changes nothing) when the balance is too low. */
	public boolean trySpend(double cores) {
		long m = toUnits(cores);
		if (m < 0 || m > coreUnits) return false;
		coreUnits -= m;
		return true;
	}
}

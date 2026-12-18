package com.zmftechnologies.marvelai.engines.brain;

import java.util.HashMap;
import java.util.Map;

/**
 * ZMF ActionDNA V1 — timeout and anti-loop protection. A task that makes no progress for too long
 * fails; targets that fail repeatedly are blacklisted for a cooldown period.
 */
public final class TaskWatchdog {
	private final int stallTicks;
	private final int blacklistTicks;
	private long startedAt, lastProgressAt;
	private double lastMetric = Double.NaN;
	private final Map<Long, Long> blacklist = new HashMap<>();
	private final Map<Long, Integer> failures = new HashMap<>();

	public TaskWatchdog(int stallTicks, int blacklistTicks) {
		this.stallTicks = stallTicks;
		this.blacklistTicks = blacklistTicks;
	}

	public void start(long now) { startedAt = now; lastProgressAt = now; lastMetric = Double.NaN; }

	/** Report a progress metric (e.g. distance to target, lower is better). Returns true if stalled. */
	public boolean stalled(long now, double metric) {
		if (Double.isNaN(lastMetric) || metric < lastMetric - 0.25) { lastMetric = metric; lastProgressAt = now; }
		return now - lastProgressAt > stallTicks;
	}

	public long elapsed(long now) { return now - startedAt; }

	public void fail(long target, long now) {
		int n = failures.merge(target, 1, Integer::sum);
		if (n >= 2) { blacklist.put(target, now + (long) blacklistTicks * n); failures.remove(target); }
	}

	public boolean blacklisted(long target, long now) {
		Long until = blacklist.get(target);
		if (until == null) return false;
		if (now > until) { blacklist.remove(target); return false; }
		return true;
	}

	public int blacklistSize() { return blacklist.size(); }
}

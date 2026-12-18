package com.zmftechnologies.marvelai.engines.brain;

import java.util.*;

/**
 * ZMF LearningDNA V1 / StrategyDNA V1 — remembers how well each strategy worked and chooses between
 * alternative methods (e.g. mine vs. explore caves vs. trade for diamonds) by expected value.
 */
public final class StrategyMemory {
	public static final class Stat { public int success; public int failure; public long totalTicks; }

	public Map<String, Stat> stats = new LinkedHashMap<>();

	public void success(String key, long ticks) { Stat s = stats.computeIfAbsent(key, k -> new Stat()); s.success++; s.totalTicks += ticks; }
	public void failure(String key, long ticks) { Stat s = stats.computeIfAbsent(key, k -> new Stat()); s.failure++; s.totalTicks += ticks; }

	/** Laplace-smoothed success rate in (0,1); 0.5 when untried. */
	public double successRate(String key) {
		Stat s = stats.get(key);
		if (s == null) return 0.5;
		return (s.success + 1.0) / (s.success + s.failure + 2.0);
	}

	/** Multiplier 0.35..1.15 applied to an objective's utility. Repeated failure pushes the AI to try something else. */
	public double confidence(String key) { return 0.35 + 0.8 * successRate(key); }

	public record Method(String key, double value, double estimatedCost, boolean available) {}

	/** Picks the available method with the highest learned expected value per unit cost. */
	public Optional<Method> best(List<Method> methods) {
		return methods.stream().filter(Method::available)
				.max(Comparator.comparingDouble(m -> m.value() * successRate(m.key()) / Math.max(1, m.estimatedCost())));
	}
}

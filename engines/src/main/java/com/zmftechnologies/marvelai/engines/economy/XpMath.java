package com.zmftechnologies.marvelai.engines.economy;

/** ZMF ExperienceDNA V1 — exact vanilla experience-point arithmetic (points, not levels). */
public final class XpMath {
	private XpMath() {}

	/** XP points needed to go from {@code level} to {@code level + 1} (vanilla formula). */
	public static int pointsForNextLevel(int level) {
		if (level >= 30) return 112 + (level - 30) * 9;
		if (level >= 15) return 37 + (level - 15) * 5;
		return 7 + level * 2;
	}

	/** Total XP points represented by a full level count. */
	public static long pointsAtLevel(int level) {
		long total = 0;
		for (int i = 0; i < level; i++) total += pointsForNextLevel(i);
		return total;
	}

	/** Total XP points a player currently holds, from level and bar progress (0..1). */
	public static long totalPoints(int level, float progress) {
		return pointsAtLevel(level) + Math.round(Math.max(0f, Math.min(1f, progress)) * pointsForNextLevel(level));
	}
}

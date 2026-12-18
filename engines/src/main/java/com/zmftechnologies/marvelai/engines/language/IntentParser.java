package com.zmftechnologies.marvelai.engines.language;

import java.util.*;

/**
 * ZMF LivingPlayer AI V4 command understanding. A deterministic parser handles all documented
 * commands offline; an optional local model may suggest an intent name, which is then validated
 * against {@link Intent.Type} — model output is never executed.
 */
public final class IntentParser {
	private final Map<String, String> heroAliases = new LinkedHashMap<>();
	private final Map<String, String> buildAliases = new LinkedHashMap<>();

	public IntentParser(Collection<String> heroIds, Collection<String> blueprintIds) {
		for (String h : heroIds) heroAliases.put(h.replace('_', ' '), h);
		heroAliases.put("doom", "god_emperor_doom");
		heroAliases.put("cap", "captain_america");
		heroAliases.put("widow", "black_widow");
		heroAliases.put("bucky", "winter_soldier");
		heroAliases.put("fury", "nick_fury");
		for (String b : blueprintIds) buildAliases.put(b.replace('_', ' '), b);
		buildAliases.put("avengers headquarters", "avengers_hq");
		buildAliases.put("avengers hq", "avengers_hq");
		buildAliases.put("castle", "castle_doom");
		buildAliases.put("tower", "stark_tower");
		buildAliases.put("palace", "asgardian_palace");
		buildAliases.put("lab", "gamma_lab");
		buildAliases.put("farmhouse", "hawkeye_farmhouse");
		buildAliases.put("house", "shelter");
		buildAliases.put("home", "shelter");
		buildAliases.put("shelter", "shelter");
	}

	public Intent parse(String raw) {
		String s = raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
		if (s.isEmpty()) return Intent.of(Intent.Type.CHAT);
		if (has(s, "give me control", "manual", "take over", "i ll take it", "stop controlling")) return Intent.of(Intent.Type.MANUAL_CONTROL);
		if (s.equals("stop") || has(s, "stop what", "cancel", "stand down")) return Intent.of(Intent.Type.STOP);
		if (has(s, "god emperor")) return Intent.of(Intent.Type.GOD_EMPEROR);
		if (has(s, "unlock every", "unlock all")) return Intent.of(Intent.Type.UNLOCK_ALL_POWERS);
		if (has(s, "research")) return Intent.of(Intent.Type.RESEARCH_POWERS);
		if (has(s, "build", "construct", "make a", "establish")) {
			if (has(s, "village")) return Intent.of(Intent.Type.HELP_VILLAGE);
			for (var e : longestFirst(buildAliases)) if (s.contains(e.getKey())) return new Intent(Intent.Type.BUILD, e.getValue());
		}
		if (has(s, "village")) return Intent.of(Intent.Type.HELP_VILLAGE);
		if (has(s, "become", "turn into", "switch to", "be ")) {
			for (var e : longestFirst(heroAliases)) if (s.contains(e.getKey())) return new Intent(Intent.Type.BECOME_HERO, e.getValue());
		}
		if (has(s, "power core", "cores")) return Intent.of(Intent.Type.GATHER_CORES);
		if (has(s, "protect", "defend", "guard")) {
			String who = has(s, "family") ? "family" : has(s, "friend") ? "friends" : "me";
			return new Intent(Intent.Type.PROTECT, who);
		}
		if (has(s, "strongest", "best equipment", "best gear", "equipment")) return Intent.of(Intent.Type.FIND_EQUIPMENT);
		if (has(s, "continue playing", "keep playing", "play for me", "autonomous", "while i watch")) return Intent.of(Intent.Type.AUTONOMOUS);
		if (has(s, "follow me", "come here", "come with me")) return Intent.of(Intent.Type.FOLLOW_ME);
		for (String r : List.of("diamond", "iron", "wood", "coal", "food", "stone", "gold"))
			if (has(s, "gather", "get", "find", "collect", "mine") && s.contains(r)) return new Intent(Intent.Type.GATHER_RESOURCE, r);
		return Intent.of(Intent.Type.CHAT);
	}

	/** Validates a model's suggested label; returns empty unless it names a real intent. */
	public static Optional<Intent.Type> validateLabel(String label) {
		if (label == null) return Optional.empty();
		String t = label.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z_]", "");
		for (Intent.Type type : Intent.Type.values()) if (type.name().equals(t)) return Optional.of(type);
		return Optional.empty();
	}

	private static boolean has(String s, String... keys) {
		for (String k : keys) if (s.contains(k)) return true;
		return false;
	}

	private static List<Map.Entry<String, String>> longestFirst(Map<String, String> m) {
		List<Map.Entry<String, String>> l = new ArrayList<>(m.entrySet());
		l.sort((a, b) -> b.getKey().length() - a.getKey().length());
		return l;
	}
}

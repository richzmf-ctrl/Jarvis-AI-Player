package com.zmftechnologies.marvelai.engines.data;

import java.util.List;
import java.util.Map;

/** ZMF HeroDNA V2 — a superhero/villain identity preset (presets/heroes.json). */
public record HeroPreset(
		int number, String id, String name, String group, String primaryColor, String energyColor,
		List<String> recommendedPowers, List<String> signaturePowers, String combatStyle,
		String headquarters, Map<String, Double> personality, String theme,
		List<ArmorStage> armorProgression, List<String> equipment) {

	public record ArmorStage(int tier, String material, String suit) {}

	public int energyColorRgb() { return parse(energyColor); }
	public int primaryColorRgb() { return parse(primaryColor); }

	/** RealitySKIN: suit name for an armor material, e.g. "netherite" -> "God Emperor Doom". */
	public String suitFor(String material) {
		if (armorProgression == null) return name;
		for (ArmorStage s : armorProgression) if (s.material().equals(material)) return s.suit();
		return name;
	}

	private static int parse(String hex) {
		if (hex == null || hex.length() < 7) return 0xFFFFFF;
		return Integer.parseInt(hex.substring(1, 7), 16);
	}
}

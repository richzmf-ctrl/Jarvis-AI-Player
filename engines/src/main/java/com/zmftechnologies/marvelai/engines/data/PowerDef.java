package com.zmftechnologies.marvelai.engines.data;

import java.util.List;

/** ZMF PowerDNA V2 — one versioned, data-driven power definition (presets/powers.json). */
public record PowerDef(
		int number, String id, String name, String category, double cost, double energyCost,
		int cooldownTicks, double damage, double range, int strength, boolean destructive,
		String mode, List<String> heroes, String description, List<String> unlockRequires) {

	public boolean isActive() { return "active".equals(mode) || "fusion".equals(mode); }
	public boolean isPassive() { return "passive".equals(mode); }
	public boolean isToggle() { return "toggle".equals(mode); }
	public List<String> heroes() { return heroes == null ? List.of() : heroes; }
	public List<String> unlockRequires() { return unlockRequires == null ? List.of() : unlockRequires; }
}

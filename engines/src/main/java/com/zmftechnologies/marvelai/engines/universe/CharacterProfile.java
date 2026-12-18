package com.zmftechnologies.marvelai.engines.universe;

import java.util.*;

/**
 * ZMF HumanDNA V1 + PersonalityDNA V1 — a fictional AI character profile. Characters inspired by real
 * people are always flagged and presented as fictional AI simulations.
 */
public final class CharacterProfile {
	public static final List<String> TRAITS = List.of("friendliness", "loyalty", "courage", "ambition", "curiosity",
			"humor", "creativity", "patience", "competitiveness", "independence", "cooperation", "cautiousness");

	public String id = UUID.randomUUID().toString();
	public String name = "Steve";
	public String username = "Steve";
	public int age = 25;
	public String appearance = "";
	public String skinFile = "";          // path to a 64x64 PNG skin, imported via the launcher
	public boolean slimModel = false;
	public String voice = "default";
	public List<String> interests = new ArrayList<>();
	public List<String> hobbies = new ArrayList<>();
	public List<String> ambitions = new ArrayList<>();
	public Map<String, Double> traits = new LinkedHashMap<>();
	/** 0..1 skill ratings: minecraft, building, combat, exploration. */
	public Map<String, Double> skills = new LinkedHashMap<>();
	public String heroId = "";
	public List<String> startingPowers = new ArrayList<>();
	public boolean inspiredByRealPerson = false;
	public String relationToUser = "";    // e.g. "brother", "friend"
	// Reserved for GEDCOM import and generational simulation (Saga II).
	public String familyId = "";
	public List<String> parentIds = new ArrayList<>();
	public String spouseId = "";

	public CharacterProfile() {
		for (String t : TRAITS) traits.put(t, 0.5);
		skills.put("minecraft", 0.6); skills.put("building", 0.5); skills.put("combat", 0.5); skills.put("exploration", 0.5);
	}

	public double trait(String t) { return traits.getOrDefault(t, 0.5); }
	public double skill(String s) { return skills.getOrDefault(s, 0.5); }

	public String displayLabel() {
		return inspiredByRealPerson ? name + " (fictional AI simulation)" : name;
	}

	/** Validates and normalises the profile; returns a list of problems (empty if valid). */
	public List<String> validate() {
		List<String> problems = new ArrayList<>();
		if (name == null || name.isBlank()) problems.add("Name is required");
		if (username == null || !username.matches("[A-Za-z0-9_]{3,16}")) problems.add("Username must be 3-16 letters, digits or _");
		for (String t : TRAITS) traits.put(t, Math.max(0, Math.min(1, trait(t))));
		skills.replaceAll((k, v) -> Math.max(0, Math.min(1, v)));
		return problems;
	}
}

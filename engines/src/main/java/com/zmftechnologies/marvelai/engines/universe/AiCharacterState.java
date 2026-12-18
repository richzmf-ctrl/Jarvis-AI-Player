package com.zmftechnologies.marvelai.engines.universe;

import com.zmftechnologies.marvelai.engines.brain.StrategyMemory;

import java.util.*;

/** ZMF MemoryDNA V2 — persistent mind of one AI inhabitant (the body lives in the Minecraft save). */
public final class AiCharacterState {
	public static final int MAX_MEMORIES = 300;

	public CharacterProfile profile = new CharacterProfile();
	public String entityUuid = "";
	public boolean alive = true;
	public int deaths;
	public String currentObjective = "";
	public String unfinishedProject = "";
	public int[] home;                  // x,y,z of the character's house, null until built
	public List<String> memories = new ArrayList<>();
	public Map<String, int[]> discoveries = new LinkedHashMap<>(); // "iron_ore" -> x,y,z
	public Map<String, Relationship> relationships = new LinkedHashMap<>();
	public StrategyMemory strategies = new StrategyMemory();
	public PlayerRecord powers = new PlayerRecord();
	public Map<String, Integer> lifetimeStats = new LinkedHashMap<>();

	public void remember(String memory) {
		memories.add(memory);
		while (memories.size() > MAX_MEMORIES) memories.remove(0);
	}

	public void stat(String key, int delta) { lifetimeStats.merge(key, delta, Integer::sum); }

	public Relationship relationshipWith(String otherId) {
		return relationships.computeIfAbsent(otherId, k -> new Relationship());
	}
}

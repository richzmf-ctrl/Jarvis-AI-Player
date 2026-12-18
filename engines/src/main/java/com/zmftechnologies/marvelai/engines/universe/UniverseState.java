package com.zmftechnologies.marvelai.engines.universe;

import java.util.*;

/** ZMF UniverseDNA V1 — everything that makes one AI SMP a persistent universe. */
public final class UniverseState {
	public static final int SCHEMA = 2;
	public static final int MAX_HISTORY = 5000;

	public String universeId = UUID.randomUUID().toString();
	public String name = "New Universe";
	public String template = "original_survival";
	public long seed;
	public long createdAt = System.currentTimeMillis();
	public String mode = "SURVIVAL";
	public int populationTarget = 5;
	public Rules rules = new Rules();
	public Map<String, PlayerRecord> players = new LinkedHashMap<>();
	public Map<String, AiCharacterState> characters = new LinkedHashMap<>();
	public List<HistoryEvent> history = new ArrayList<>();
	public List<CollectionRecord> collection = new ArrayList<>();
	/** Reserved for V0.2.0 multiverse: parent universe and branch point. Existing worlds stay valid. */
	public String parentUniverseId = "";
	public long branchedAtGameTime = -1;

	public static final class Rules {
		public boolean destructivePowers = false;
		public boolean unlimitedEnergy = false;
		public boolean cooldownsDisabled = false;
		public boolean invulnerable = false;
		public boolean unlimitedFlight = false;
		public boolean maxStrength = false;
		public boolean creativeInstantBuild = false;
		public boolean aiPowers = true;
		public boolean cinematics = true;
		public int aiSimulationRadius = 96;
		public int aiThinkIntervalTicks = 10;
	}

	public PlayerRecord player(String uuid, String name) {
		PlayerRecord r = players.computeIfAbsent(uuid, k -> new PlayerRecord());
		if (name != null && !name.isEmpty()) r.name = name;
		return r;
	}

	public void record(long gameTime, String type, String actor, String text) {
		history.add(new HistoryEvent(System.currentTimeMillis(), gameTime, type, actor, text));
		while (history.size() > MAX_HISTORY) history.remove(0);
	}
}

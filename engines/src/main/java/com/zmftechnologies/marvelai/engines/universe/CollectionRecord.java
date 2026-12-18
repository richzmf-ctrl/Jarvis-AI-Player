package com.zmftechnologies.marvelai.engines.universe;

import java.util.*;

/** ZMF CollectionDNA V1 — a saved snapshot of a character. Saving never removes the original. */
public final class CollectionRecord {
	public String recordId = UUID.randomUUID().toString();
	public long savedAt = System.currentTimeMillis();
	public String originUniverseId = "";
	public String originUniverseName = "";
	public CharacterProfile profile = new CharacterProfile();
	public List<String> powers = new ArrayList<>();
	public List<String> memories = new ArrayList<>();
	public Map<String, String> relationships = new LinkedHashMap<>();
	public String historicalSignificance = "";
}

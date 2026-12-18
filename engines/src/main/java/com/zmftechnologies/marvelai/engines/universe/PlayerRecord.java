package com.zmftechnologies.marvelai.engines.universe;

import com.zmftechnologies.marvelai.engines.economy.CoreLedger;

import java.util.*;

/** Per-player progression inside one universe (the user, or an AI character's power state). */
public final class PlayerRecord {
	public String name = "";
	public long coreUnits;
	public long lifetimeCoreUnits;
	public Set<String> unlockedPowers = new LinkedHashSet<>();
	public Set<String> disabledPowers = new LinkedHashSet<>();
	public Map<String, Integer> powerLevels = new LinkedHashMap<>();
	public Map<String, Integer> unlockedEffects = new LinkedHashMap<>();
	public Set<String> activeEffects = new LinkedHashSet<>();
	public Set<String> activeToggles = new LinkedHashSet<>();
	public List<String> wheel = new ArrayList<>();
	public String heroId = "";
	public String controlMode = "MANUAL";
	public double energy = 100;
	public boolean autoXp = false;
	public long xpReservePoints = 0;
	public int xpPercent = 100;
	public List<String> conversionLog = new ArrayList<>();

	public CoreLedger ledger() { return new CoreLedger(coreUnits, lifetimeCoreUnits); }
	public void store(CoreLedger l) { coreUnits = l.coreUnits(); lifetimeCoreUnits = l.lifetimeEarnedUnits(); }
	public double cores() { return coreUnits / (double) CoreLedger.SCALE; }

	public boolean hasPower(String id) { return unlockedPowers.contains(id); }
	public boolean powerEnabled(String id) { return hasPower(id) && !disabledPowers.contains(id); }
	public int level(String id) { return powerLevels.getOrDefault(id, 1); }

	public void log(String line) {
		conversionLog.add(line);
		while (conversionLog.size() > 200) conversionLog.remove(0);
	}
}

package com.zmf.ai.powerdna;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** PowerDNA output: the best real equivalent for each slot and ability, plus what is unavailable. */
public final class HeroLoadout {
    public String heroId;
    public String heroName;
    public Map<String, CandidateScore> slots = new LinkedHashMap<>();
    public List<CandidateScore> support = new ArrayList<>();
    public List<AbilityCoverage> coverage = new ArrayList<>();
    public Map<String, Integer> obtainGoals = new LinkedHashMap<>();
    public List<String> unavailable = new ArrayList<>();
    public List<String> notes = new ArrayList<>();

    public record AbilityCoverage(String abilityId, String abilityName, String bestItem, boolean verified, String status) {}

    public double completion(Map<String, Integer> inventory) {
        if (obtainGoals.isEmpty()) return 1.0;
        double have = 0;
        for (var e : obtainGoals.entrySet()) have += Math.min(1.0, inventory.getOrDefault(e.getKey(), 0) / (double) e.getValue());
        return have / obtainGoals.size();
    }

    public List<String> missing(Map<String, Integer> inventory) {
        List<String> m = new ArrayList<>();
        for (var e : obtainGoals.entrySet()) if (inventory.getOrDefault(e.getKey(), 0) < e.getValue()) m.add(e.getKey());
        return m;
    }
}

package com.zmf.ai.marvel.power;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything PowerDNA, SacrificeDNA, ExperienceDNA and AscensionDNA store for one character
 * (the user or an AI character) in one universe. Serialised with Gson to
 * {@code <world>/zmf-universe/powers/<id>.json}; {@link #schema} drives save migration.
 */
public final class PowerProfile {
    public static final int SCHEMA = 1;

    public int schema = SCHEMA;
    public String id = "";
    public String name = "";
    /** Whole Power Cores plus fractional Core Energy (e.g. 2.37 = 2 cores + 37% of the next). */
    public double cores;
    public double lifetimeCores;
    /** survival | enhanced | cosmic | ascension | god_emperor */
    public String mode = "survival";
    public Set<String> unlocked = new LinkedHashSet<>();
    /** Sustained (passive/toggle) powers that are switched on. */
    public Set<String> enabled = new LinkedHashSet<>();
    public Map<String, Double> level = new LinkedHashMap<>();
    /** Powers the AI may use on its own for this character (default: yes). */
    public Map<String, Boolean> aiUse = new LinkedHashMap<>();
    public List<String> wheel = new ArrayList<>();
    public String selected = "";
    /** Power Fusion loadout (max 6). */
    public List<String> loadout = new ArrayList<>();
    public Set<String> effectsUnlocked = new LinkedHashSet<>();
    public Set<String> effectsOn = new LinkedHashSet<>();
    public Map<String, Integer> effectAmp = new LinkedHashMap<>();
    public double energy = 100, maxEnergy = 100;
    /** Game time (ticks) until each power can be used again. */
    public Map<String, Long> cooldownUntil = new LinkedHashMap<>();
    public int xpReserve = 0;
    public boolean autoConvertXp = false;
    public List<Earning> earnings = new ArrayList<>();
    public String hero = "";
    /** Enabled powers remembered per hero identity for instant character switching. */
    public Map<String, List<String>> heroLoadouts = new LinkedHashMap<>();
    public boolean skipCinematics = false;
    /** God Emperor sandbox switches (only honoured while mode == god_emperor). */
    public boolean godNoCost = true, godNoEnergy = true, godNoCooldown = true, godNoLimits = true, godNoDamage = true, godFreeFlight = true;
    /** Recently processed request ids, to make sacrifices and conversions idempotent. */
    public List<String> recentNonces = new ArrayList<>();

    public record Earning(long time, String source, double cores) {}

    public boolean god() { return "god_emperor".equals(mode); }

    public double multiplier() {
        return switch (mode) {
            case "enhanced" -> 5;
            case "cosmic" -> 25;
            case "ascension", "god_emperor" -> 100;
            default -> 1;
        };
    }

    public double levelOf(String power) {
        double v = level.getOrDefault(power, 1.0);
        double max = god() && godNoLimits ? 5.0 : 2.0;
        return Math.max(0.25, Math.min(max, v));
    }

    public boolean aiMayUse(String power) { return aiUse.getOrDefault(power, true); }

    /** Records a nonce; false if it was already processed (duplicate request). */
    public boolean acceptNonce(String nonce) {
        if (nonce == null || nonce.isEmpty()) return true;
        if (recentNonces.contains(nonce)) return false;
        recentNonces.add(nonce);
        while (recentNonces.size() > 64) recentNonces.remove(0);
        return true;
    }

    public void earn(long time, String source, double amount) {
        cores += amount;
        lifetimeCores += amount;
        earnings.add(new Earning(time, source, amount));
        while (earnings.size() > 200) earnings.remove(0);
    }

    /** Fills fields added by later schema versions. */
    public void migrate() {
        if (unlocked == null) unlocked = new LinkedHashSet<>();
        if (enabled == null) enabled = new LinkedHashSet<>();
        if (level == null) level = new LinkedHashMap<>();
        if (aiUse == null) aiUse = new LinkedHashMap<>();
        if (wheel == null) wheel = new ArrayList<>();
        if (loadout == null) loadout = new ArrayList<>();
        if (effectsUnlocked == null) effectsUnlocked = new LinkedHashSet<>();
        if (effectsOn == null) effectsOn = new LinkedHashSet<>();
        if (effectAmp == null) effectAmp = new LinkedHashMap<>();
        if (cooldownUntil == null) cooldownUntil = new LinkedHashMap<>();
        if (earnings == null) earnings = new ArrayList<>();
        if (recentNonces == null) recentNonces = new ArrayList<>();
        if (heroLoadouts == null) heroLoadouts = new LinkedHashMap<>();
        if (maxEnergy <= 0) maxEnergy = 100;
        schema = SCHEMA;
    }
}

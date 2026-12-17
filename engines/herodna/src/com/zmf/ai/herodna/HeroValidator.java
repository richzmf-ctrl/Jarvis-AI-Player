package com.zmf.ai.herodna;

import com.zmf.ai.itemdna.Abilities;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Schema and game-rule validation for HeroDNA presets. */
public final class HeroValidator {
    private HeroValidator() {}

    private static final Set<String> SLOTS = Set.of("mainhand", "offhand", "ranged", "head", "chest", "legs", "feet", "support");
    private static final Set<String> STAGES = Set.of("origin", "training", "identity", "powers", "headquarters", "avenger", "evolution");
    /** Vanilla mutually exclusive enchantment groups (the registry's exclusive sets are authoritative in-game). */
    private static final List<Set<String>> EXCLUSIVE = List.of(
            Set.of("minecraft:riptide", "minecraft:loyalty"),
            Set.of("minecraft:riptide", "minecraft:channeling"),
            Set.of("minecraft:infinity", "minecraft:mending"),
            Set.of("minecraft:multishot", "minecraft:piercing"),
            Set.of("minecraft:sharpness", "minecraft:smite"),
            Set.of("minecraft:sharpness", "minecraft:bane_of_arthropods"),
            Set.of("minecraft:smite", "minecraft:bane_of_arthropods"),
            Set.of("minecraft:protection", "minecraft:blast_protection"),
            Set.of("minecraft:protection", "minecraft:fire_protection"),
            Set.of("minecraft:protection", "minecraft:projectile_protection"),
            Set.of("minecraft:silk_touch", "minecraft:fortune"),
            Set.of("minecraft:density", "minecraft:breach"),
            Set.of("minecraft:depth_strider", "minecraft:frost_walker"));

    public static List<String> validate(HeroPreset p) {
        List<String> e = new ArrayList<>();
        if (p == null) { e.add("empty preset"); return e; }
        if (p.schemaVersion < 1 || p.schemaVersion > HeroPreset.SCHEMA_VERSION) e.add("unsupported schemaVersion " + p.schemaVersion);
        if (p.id == null || !p.id.matches("[a-z0-9_\\-]{2,48}")) e.add("id must be 2-48 chars of a-z 0-9 _ -");
        if (blank(p.name)) e.add("name is required");
        if (!"hero".equals(p.alignment) && !"villain".equals(p.alignment) && !"neutral".equals(p.alignment)) e.add("alignment must be hero, villain or neutral");
        if (p.abilities == null || p.abilities.isEmpty()) e.add("at least one ability is required");
        else {
            Set<String> ids = new HashSet<>();
            for (HeroPreset.Ability a : p.abilities) {
                if (blank(a.id)) { e.add("ability without id"); continue; }
                if (!ids.add(a.id)) e.add("duplicate ability " + a.id);
                if (a.tags.isEmpty()) e.add("ability " + a.id + " has no tags");
                for (String t : a.tags) if (!Abilities.VOCABULARY.contains(t)) e.add("ability " + a.id + ": unknown tag '" + t + "'");
                if (a.weight <= 0 || a.weight > 10) e.add("ability " + a.id + ": weight must be in (0,10]");
            }
        }
        for (HeroPreset.Equivalent q : p.vanillaEquivalents) {
            if (q.item == null || !q.item.contains(":")) { e.add("equivalent item must be namespaced: " + q.item); continue; }
            if (!SLOTS.contains(q.slot)) e.add(q.item + ": bad slot " + q.slot);
            if (q.count < 1 || q.count > 2304) e.add(q.item + ": count out of range");
            for (String t : q.abilities) if (!Abilities.VOCABULARY.contains(t)) e.add(q.item + ": unknown ability '" + t + "'");
            for (Set<String> ex : EXCLUSIVE) if (q.enchantments.containsAll(ex)) e.add(q.item + ": enchantments " + ex + " are mutually exclusive in Minecraft");
        }
        for (HeroPreset.ModdedPriority m : p.moddedPriorities) {
            if (m.keywords.isEmpty() && m.abilities.isEmpty()) e.add("modded priority " + m.name + " needs keywords or abilities");
            for (String t : m.abilities) if (!Abilities.VOCABULARY.contains(t)) e.add("modded priority " + m.name + ": unknown ability '" + t + "'");
        }
        for (HeroPreset.Stage s : p.progression) if (s.stage == null || !STAGES.contains(s.stage)) e.add("unknown progression stage " + s.stage);
        if (inRange(p.combat.aggression) || inRange(p.combat.caution) || inRange(p.personality.riskTolerance)
                || inRange(p.personality.buildPreference) || inRange(p.personality.explorePreference)) e.add("personality/combat values must be within 0..1");
        return e;
    }

    private static boolean inRange(double v) { return v < 0 || v > 1; }
    private static boolean blank(String s) { return s == null || s.isBlank(); }
}

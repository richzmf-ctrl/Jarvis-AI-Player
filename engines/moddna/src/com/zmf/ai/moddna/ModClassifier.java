package com.zmf.ai.moddna;

import com.zmf.ai.itemdna.ItemCategory;
import com.zmf.ai.itemdna.ItemRecord;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Classifies installed mods from their metadata and the content they actually register. */
public final class ModClassifier {
    private ModClassifier() {}

    private static final Map<ModCategory, List<String>> KEYWORDS = new EnumMap<>(Map.ofEntries(
            Map.entry(ModCategory.SUPERHERO, List.of("hero", "marvel", "avenger", "super power", "superpower", "iron man", "ironman", "thor", "hulk", "suit", "fisk", "heroes", "villain", "mutant")),
            Map.entry(ModCategory.MAGIC, List.of("magic", "spell", "mana", "wizard", "arcane", "ritual", "rune", "sorcery", "botania", "enchant")),
            Map.entry(ModCategory.TECHNOLOGY, List.of("tech", "machine", "energy", "power", "industrial", "create", "automation", "redstone", "generator", "reactor", "mekanism")),
            Map.entry(ModCategory.WEAPONS, List.of("weapon", "sword", "gun", "bow", "combat", "battle", "blade", "spear")),
            Map.entry(ModCategory.ARMOR, List.of("armor", "armour", "suit", "gear")),
            Map.entry(ModCategory.TRANSPORTATION, List.of("vehicle", "car", "plane", "train", "jetpack", "elevator", "boat", "transport", "travel")),
            Map.entry(ModCategory.FURNITURE, List.of("furniture", "decor", "chair", "table", "interior")),
            Map.entry(ModCategory.BUILDING, List.of("building", "block", "construct", "architecture", "chisel", "blueprint")),
            Map.entry(ModCategory.WORLDGEN, List.of("biome", "terrain", "worldgen", "world gen", "structure", "ore gen", "village")),
            Map.entry(ModCategory.DIMENSIONS, List.of("dimension", "realm", "twilight", "aether", "portal", "planet", "space")),
            Map.entry(ModCategory.LIBRARY, List.of("library", "api", "lib", "core", "config")),
            Map.entry(ModCategory.PERFORMANCE, List.of("sodium", "lithium", "performance", "optimi", "fps", "ferrite", "modernfix"))));

    public static Map<ModCategory, String> classify(ModInfo mod, List<ItemRecord> items) {
        Map<ModCategory, String> out = new EnumMap<>(ModCategory.class);
        String text = (mod.id + " " + mod.name + " " + mod.description).toLowerCase(Locale.ROOT);
        for (var e : KEYWORDS.entrySet())
            for (String k : e.getValue())
                if (text.contains(k)) { out.putIfAbsent(e.getKey(), "metadata mentions '" + k + "'"); break; }
        if (items != null && !items.isEmpty()) {
            long weapons = items.stream().filter(r -> r.category == ItemCategory.WEAPON || r.category == ItemCategory.RANGED_WEAPON).count();
            long armor = items.stream().filter(r -> r.category == ItemCategory.ARMOR).count();
            long blocks = items.stream().filter(r -> r.category == ItemCategory.BLOCK).count();
            long heroic = items.stream().filter(r -> r.hasAbility("flight") || r.hasAbility("energy_projection") || r.hasAbility("lightning") || r.hasAbility("transformation")).count();
            if (weapons >= 3) out.putIfAbsent(ModCategory.WEAPONS, weapons + " weapons registered");
            if (armor >= 4) out.putIfAbsent(ModCategory.ARMOR, armor + " armor pieces registered");
            if (blocks >= 20 && blocks > items.size() * 0.6) out.putIfAbsent(ModCategory.BUILDING, blocks + " blocks registered");
            if (heroic >= 2) out.putIfAbsent(ModCategory.SUPERHERO, heroic + " items with superhero-like abilities");
        }
        if (out.isEmpty()) out.put(ModCategory.OTHER, "no category signals");
        return out;
    }
}

package com.zmf.ai.itemdna;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Derives function, scores, abilities, acquisition and hero applications for an item
 * from its registry data. Nothing here depends on a hardcoded list of modded item ids.
 */
public final class ItemAnalyzer {
    private ItemAnalyzer() {}

    private static final Map<String, String> HERO_APPLICATIONS = Map.ofEntries(
            Map.entry("flight", "aerial mobility (Iron Man, Thor)"),
            Map.entry("glide", "gliding mobility (Iron Man, Thor, Black Widow escapes)"),
            Map.entry("energy_projection", "energy weapons (Iron Man repulsors)"),
            Map.entry("ranged_precision", "long-range combat (Hawkeye, Black Widow)"),
            Map.entry("precision", "precision attacks (Hawkeye, Black Widow)"),
            Map.entry("melee_power", "melee combat (Captain America, Thor, Hulk)"),
            Map.entry("heavy_impact", "ground-impact attacks (Thor, Hulk)"),
            Map.entry("lightning", "lightning manipulation (Thor)"),
            Map.entry("weather_control", "weather control (Thor)"),
            Map.entry("shield_defense", "shield combat (Captain America)"),
            Map.entry("throwable_return", "returning thrown weapon (Thor, Captain America)"),
            Map.entry("stealth", "stealth and infiltration (Black Widow)"),
            Map.entry("invisibility", "infiltration (Black Widow)"),
            Map.entry("agility", "agility (Black Widow, Captain America, Hawkeye)"),
            Map.entry("speed", "speed (Captain America, Black Widow)"),
            Map.entry("jump", "super jumping (Hulk)"),
            Map.entry("strength", "super strength (Hulk, Captain America, Thor)"),
            Map.entry("regeneration", "regeneration (Hulk, Captain America)"),
            Map.entry("resistance", "durability (Hulk, Thor, Captain America)"),
            Map.entry("durability", "durability (Hulk, Thor)"),
            Map.entry("technology", "advanced technology (Iron Man)"),
            Map.entry("automation", "automated defenses (Iron Man)"),
            Map.entry("engineering", "engineering (Iron Man, Bruce Banner)"),
            Map.entry("explosives", "explosive ordnance (Hawkeye trick arrows, Iron Man)"),
            Map.entry("trick_arrows", "trick arrows (Hawkeye)"),
            Map.entry("grappling", "grappling (Black Widow, Hawkeye)"),
            Map.entry("teleport", "rapid repositioning / escape (Black Widow)"),
            Map.entry("stun", "stun weapons (Black Widow's Widow's Bite)"),
            Map.entry("transformation", "transformation (Hulk)"),
            Map.entry("gamma", "gamma abilities (Hulk)"),
            Map.entry("heavy_armor", "powered/heavy armor (Iron Man, Hulk)"),
            Map.entry("light_armor", "tactical suit (Black Widow, Hawkeye)"),
            Map.entry("fall_protection", "safe landings (Black Widow, Hawkeye)"),
            Map.entry("magic", "magical abilities (Thor)"),
            Map.entry("healing", "field healing (all heroes)"),
            Map.entry("fire_resistance", "heat protection (Iron Man)"),
            Map.entry("water_breathing", "underwater operations"),
            Map.entry("night_vision", "night operations (Black Widow, Hawkeye)"),
            Map.entry("survival", "survival skills (Hawkeye)"));

    public static void analyze(ItemRecord r, ItemKnowledgeBase kb) {
        r.abilities.clear();
        r.notes.clear();
        r.heroUses.clear();
        r.craftedFrom.clear();
        String path = r.path();
        String kind = ToolTiers.kindOf(r.id);
        double dmg = r.attr("attack_damage");
        double spd = r.attr("attack_speed");
        double armor = r.attr("armor");
        double tough = r.attr("armor_toughness");
        double kb2 = r.attr("knockback_resistance");
        double move = r.attr("movement_speed");
        boolean ranged = r.attr("zmf:ranged") > 0 || path.equals("bow") || path.equals("crossbow");

        // ---- category ----
        boolean armorSlot = r.equipSlot == EquipSlot.HEAD || r.equipSlot == EquipSlot.CHEST
                || r.equipSlot == EquipSlot.LEGS || r.equipSlot == EquipSlot.FEET || r.equipSlot == EquipSlot.BODY;
        if (path.equals("elytra") || path.equals("firework_rocket") || path.equals("ender_pearl") || path.equals("wind_charge")) r.category = ItemCategory.MOBILITY;
        else if (armorSlot && armor > 0) r.category = ItemCategory.ARMOR;
        else if (path.endsWith("shield") || r.tags.contains("c:tools/shield") || r.tags.contains("c:shields")) r.category = ItemCategory.SHIELD;
        else if (ranged) r.category = ItemCategory.RANGED_WEAPON;
        else if (kind.equals("sword") || path.equals("mace") || path.equals("trident") || (dmg >= 3 && kind.isEmpty() && !r.isBlockItem)) r.category = ItemCategory.WEAPON;
        else if (!kind.isEmpty()) r.category = ItemCategory.TOOL;
        else if (r.nutrition > 0) r.category = ItemCategory.FOOD;
        else if (!r.effects.isEmpty()) r.category = ItemCategory.POTION;
        else if (r.tags.contains("minecraft:arrows") || path.endsWith("arrow")) r.category = ItemCategory.PROJECTILE;
        else if (armorSlot) r.category = ItemCategory.MOBILITY.equals(r.category) ? r.category : ItemCategory.UTILITY;
        else if (r.isBlockItem) r.category = ItemCategory.BLOCK;
        else r.category = ItemCategory.MATERIAL;

        // ---- scores (0..1) ----
        double perHit = 1 + dmg;
        double rate = Math.max(0.25, 4 + spd);
        r.combat = dmg > 0 ? clamp(0.5 * perHit / 12.0 + 0.5 * (perHit * rate) / 16.0) : 0;
        if (r.category == ItemCategory.RANGED_WEAPON) r.combat = Math.max(r.combat, path.equals("crossbow") ? 0.55 : 0.5);
        if (path.equals("mace")) r.combat = Math.max(r.combat, 0.8);
        if (path.equals("trident")) r.combat = Math.max(r.combat, 0.7);
        r.defense = clamp(armor / 8.0 * 0.75 + tough / 3.0 * 0.15 + kb2 * 1.0 * 0.1);
        if (r.category == ItemCategory.SHIELD) r.defense = Math.max(r.defense, 0.6);
        r.mobility = clamp(move * 10);
        if (path.equals("elytra")) r.mobility = 0.9;
        if (path.equals("firework_rocket")) r.mobility = 0.6;
        if (path.equals("ender_pearl")) r.mobility = 0.5;
        if (path.equals("wind_charge")) r.mobility = 0.4;

        // ---- verified abilities ----
        List<String> vv = Abilities.VANILLA_VERIFIED.get(r.id);
        if (vv != null) vv.forEach(a -> r.abilities.put(a, true));
        String vn = Abilities.VANILLA_NOTES.get(r.id);
        if (vn != null) r.notes.add(vn);
        for (String e : r.effects) {
            List<String> ea = Abilities.EFFECT_ABILITIES.get(e);
            if (ea != null) ea.forEach(a -> r.abilities.put(a, true));
        }
        if (dmg >= 6) r.abilities.put("melee_power", true);
        if (perHit >= 9) r.abilities.put("strength", true);
        if (r.category == ItemCategory.ARMOR) {
            r.abilities.put(armor >= 6 || tough >= 2 ? "heavy_armor" : "light_armor", true);
            if (tough > 0 || armor >= 6) r.abilities.put("durability", true);
        }
        if (kb2 > 0) r.abilities.put("resistance", true);
        if (move > 0) r.abilities.put("speed", true);
        if (r.category == ItemCategory.RANGED_WEAPON) r.abilities.put("ranged_precision", true);
        if (r.category == ItemCategory.SHIELD) r.abilities.put("shield_defense", true);

        // ---- inferred (unverified) abilities, only for content we cannot read mechanically ----
        if (!r.isVanilla()) {
            StringBuilder text = new StringBuilder(r.id).append(' ').append(r.displayName == null ? "" : r.displayName);
            for (String d : r.description) text.append(' ').append(d);
            for (String t : r.tags) text.append(' ').append(t);
            boolean any = false;
            for (var e : Abilities.inferFromText(text.toString()).entrySet()) {
                if (!r.abilities.containsKey(e.getKey())) { r.abilities.put(e.getKey(), false); any = true; }
            }
            if (any) r.notes.add("Some abilities are inferred from the item's name/description/tags and are UNVERIFIED until a mod adapter or a safe in-game test confirms them.");
        }

        // ---- function ----
        r.function = switch (r.category) {
            case WEAPON -> "Melee weapon (" + fmt(perHit) + " damage per hit)";
            case RANGED_WEAPON -> "Ranged weapon";
            case ARMOR -> "Armor for " + r.equipSlot.name().toLowerCase() + " (" + fmt(armor) + " armor" + (tough > 0 ? ", " + fmt(tough) + " toughness" : "") + ")";
            case SHIELD -> "Shield (blocks attacks)";
            case TOOL -> "Tool: " + kind + (ToolTiers.tierOf(r.id) > 0 ? " tier " + ToolTiers.tierOf(r.id) : "");
            case FOOD -> "Food (" + r.nutrition + " hunger" + (r.effects.isEmpty() ? "" : ", effects " + r.effects) + ")";
            case POTION -> "Consumable effects " + r.effects;
            case PROJECTILE -> "Ammunition";
            case MOBILITY -> "Mobility equipment";
            case BLOCK -> "Placeable block";
            case MATERIAL -> "Crafting material";
            default -> "Utility item";
        };

        // ---- acquisition ----
        if (kb != null) {
            List<String> ways = new ArrayList<>();
            for (GatherRule g : kb.gatherRulesFor(r.id)) {
                ways.add(g.method.name().toLowerCase() + " " + String.join("/", g.sources)
                        + (g.tool.isEmpty() ? "" : " with " + g.tool + " tier>=" + g.minTier));
            }
            for (RecipeRecord rec : kb.recipesFor(r.id)) {
                Set<String> ing = new LinkedHashSet<>();
                for (List<String> alts : rec.ingredients) if (!alts.isEmpty()) ing.add(alts.get(0) + (alts.size() > 1 ? " (or " + (alts.size() - 1) + " alternatives)" : ""));
                r.craftedFrom.addAll(ing);
                ways.add(rec.kind.name().toLowerCase() + (rec.needsCraftingTable() ? " at crafting table" : "") + ": " + String.join(" + ", ing));
                if (ways.size() > 4) break;
            }
            r.acquisition = ways.isEmpty() ? "No recipe or gather rule found (loot, trade or creative only, or unreadable)" : String.join("; ", ways);
        }

        // ---- hero applications ----
        for (String a : r.abilities.keySet()) {
            String app = HERO_APPLICATIONS.get(a);
            if (app != null && !r.heroUses.contains(app)) r.heroUses.add(app + (r.abilities.get(a) ? "" : " [unverified]"));
        }
    }

    private static double clamp(double v) { return Math.max(0, Math.min(1, v)); }
    private static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((int) v) : String.format("%.1f", v); }
}

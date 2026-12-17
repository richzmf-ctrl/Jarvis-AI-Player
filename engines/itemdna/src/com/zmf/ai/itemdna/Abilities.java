package com.zmf.ai.itemdna;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Canonical ability vocabulary shared by ItemDNA, PowerDNA and HeroDNA.
 *
 * Abilities are "verified" only when they come from mechanics the game actually implements
 * and that we can read (attributes, food/potion effects, known vanilla behaviour). Abilities
 * inferred from names or descriptions are kept but marked unverified.
 */
public final class Abilities {
    private Abilities() {}

    public static final Set<String> VOCABULARY = Set.of(
            "flight", "glide", "energy_projection", "ranged_precision", "melee_power", "heavy_impact",
            "lightning", "weather_control", "shield_defense", "throwable_return", "stealth", "invisibility",
            "agility", "speed", "jump", "strength", "regeneration", "resistance", "fire_resistance",
            "water_breathing", "night_vision", "technology", "automation", "explosives", "grappling",
            "trick_arrows", "heavy_armor", "light_armor", "durability", "transformation", "teleport",
            "healing", "magic", "gamma", "engineering", "fall_protection", "stun", "precision", "survival");

    /** Vanilla mechanics we know to be real. Value = abilities, all verified. */
    static final Map<String, List<String>> VANILLA_VERIFIED = new LinkedHashMap<>();
    /** Known caveats for vanilla mechanics. */
    static final Map<String, String> VANILLA_NOTES = new LinkedHashMap<>();

    static {
        v("minecraft:elytra", "glide", "flight");
        n("minecraft:elytra", "Gliding only; sustained flight needs firework rockets.");
        v("minecraft:firework_rocket", "flight", "explosives");
        n("minecraft:firework_rocket", "Boosts elytra flight; can be loaded into a crossbow as a projectile.");
        v("minecraft:trident", "ranged_precision", "melee_power", "throwable_return");
        n("minecraft:trident", "Lightning requires Channeling during a thunderstorm; Riptide is exclusive with Loyalty/Channeling and needs rain or water.");
        v("minecraft:mace", "heavy_impact", "melee_power");
        n("minecraft:mace", "Smash attack damage scales with fall distance.");
        v("minecraft:shield", "shield_defense");
        n("minecraft:shield", "Blocks frontal attacks; vanilla shields cannot be thrown.");
        v("minecraft:bow", "ranged_precision", "precision");
        v("minecraft:crossbow", "ranged_precision", "precision");
        v("minecraft:arrow", "ranged_precision");
        v("minecraft:spectral_arrow", "trick_arrows", "precision");
        v("minecraft:tipped_arrow", "trick_arrows");
        v("minecraft:ender_pearl", "teleport", "agility");
        v("minecraft:wind_charge", "jump", "agility");
        v("minecraft:totem_of_undying", "survival", "regeneration");
        v("minecraft:golden_apple", "regeneration", "healing");
        v("minecraft:enchanted_golden_apple", "regeneration", "resistance", "fire_resistance");
        v("minecraft:beacon", "strength", "speed", "resistance", "regeneration", "jump");
        n("minecraft:beacon", "Requires a pyramid of mineral blocks and a payment item.");
        v("minecraft:redstone", "technology", "automation");
        v("minecraft:repeater", "technology");
        v("minecraft:comparator", "technology");
        v("minecraft:observer", "technology", "automation");
        v("minecraft:piston", "technology", "engineering");
        v("minecraft:sticky_piston", "technology", "engineering");
        v("minecraft:dispenser", "technology", "automation");
        v("minecraft:tnt", "explosives");
        v("minecraft:fishing_rod", "grappling");
        n("minecraft:fishing_rod", "Can pull entities; it is not a true grappling hook.");
        v("minecraft:spyglass", "precision");
        v("minecraft:iron_block", "technology");
        v("minecraft:lightning_rod", "lightning");
        n("minecraft:lightning_rod", "Attracts natural lightning during thunderstorms only.");
        v("minecraft:turtle_helmet", "water_breathing");
        v("minecraft:carved_pumpkin", "stealth");
        n("minecraft:carved_pumpkin", "Prevents endermen from becoming hostile when looked at.");
    }

    private static void v(String id, String... a) { VANILLA_VERIFIED.put(id, List.of(a)); }
    private static void n(String id, String note) { VANILLA_NOTES.put(id, note); }

    /** Mob effect id -> abilities. Effects are read from food/potion components, so they are verified. */
    public static final Map<String, List<String>> EFFECT_ABILITIES = Map.ofEntries(
            Map.entry("minecraft:invisibility", List.of("invisibility", "stealth")),
            Map.entry("minecraft:speed", List.of("speed", "agility")),
            Map.entry("minecraft:strength", List.of("strength", "melee_power")),
            Map.entry("minecraft:jump_boost", List.of("jump", "agility")),
            Map.entry("minecraft:regeneration", List.of("regeneration", "healing")),
            Map.entry("minecraft:resistance", List.of("resistance", "durability")),
            Map.entry("minecraft:fire_resistance", List.of("fire_resistance")),
            Map.entry("minecraft:water_breathing", List.of("water_breathing")),
            Map.entry("minecraft:night_vision", List.of("night_vision", "stealth")),
            Map.entry("minecraft:slow_falling", List.of("fall_protection", "glide")),
            Map.entry("minecraft:instant_health", List.of("healing")),
            Map.entry("minecraft:absorption", List.of("durability")),
            Map.entry("minecraft:health_boost", List.of("durability")),
            Map.entry("minecraft:levitation", List.of("flight")),
            Map.entry("minecraft:haste", List.of("engineering")),
            Map.entry("minecraft:slowness", List.of("stun")),
            Map.entry("minecraft:weakness", List.of("stun")));

    /** Enchantment id -> abilities granted to the enchanted item. */
    public static final Map<String, List<String>> ENCHANT_ABILITIES = Map.ofEntries(
            Map.entry("minecraft:channeling", List.of("lightning")),
            Map.entry("minecraft:riptide", List.of("flight", "agility")),
            Map.entry("minecraft:loyalty", List.of("throwable_return")),
            Map.entry("minecraft:feather_falling", List.of("fall_protection", "agility")),
            Map.entry("minecraft:protection", List.of("resistance", "durability")),
            Map.entry("minecraft:blast_protection", List.of("resistance")),
            Map.entry("minecraft:fire_protection", List.of("fire_resistance")),
            Map.entry("minecraft:projectile_protection", List.of("resistance")),
            Map.entry("minecraft:sharpness", List.of("melee_power")),
            Map.entry("minecraft:smite", List.of("melee_power")),
            Map.entry("minecraft:power", List.of("ranged_precision")),
            Map.entry("minecraft:punch", List.of("ranged_precision")),
            Map.entry("minecraft:flame", List.of("energy_projection")),
            Map.entry("minecraft:infinity", List.of("ranged_precision")),
            Map.entry("minecraft:multishot", List.of("ranged_precision")),
            Map.entry("minecraft:piercing", List.of("precision")),
            Map.entry("minecraft:quick_charge", List.of("agility")),
            Map.entry("minecraft:swift_sneak", List.of("stealth")),
            Map.entry("minecraft:soul_speed", List.of("speed")),
            Map.entry("minecraft:depth_strider", List.of("speed")),
            Map.entry("minecraft:density", List.of("heavy_impact")),
            Map.entry("minecraft:breach", List.of("heavy_impact")),
            Map.entry("minecraft:wind_burst", List.of("jump", "flight")),
            Map.entry("minecraft:unbreaking", List.of("durability")),
            Map.entry("minecraft:mending", List.of("durability", "regeneration")),
            Map.entry("minecraft:thorns", List.of("resistance")),
            Map.entry("minecraft:knockback", List.of("strength")),
            Map.entry("minecraft:fire_aspect", List.of("energy_projection")));

    /** Keyword -> abilities, used for inference on unfamiliar (usually modded) content. Always unverified. */
    public static final Map<String, List<String>> KEYWORDS = new LinkedHashMap<>();
    static {
        k("jetpack", "flight", "technology"); k("jet_pack", "flight", "technology"); k("wing", "flight", "glide");
        k("glider", "glide"); k("flight", "flight"); k("fly", "flight"); k("thruster", "flight", "technology");
        k("repulsor", "energy_projection", "technology"); k("laser", "energy_projection", "technology");
        k("blaster", "energy_projection", "ranged_precision"); k("cannon", "energy_projection", "explosives");
        k("beam", "energy_projection"); k("plasma", "energy_projection", "technology"); k("energy", "energy_projection", "technology");
        k("arc_reactor", "technology", "energy_projection"); k("reactor", "technology");
        k("power_armor", "heavy_armor", "technology"); k("powered", "technology"); k("exosuit", "heavy_armor", "technology");
        k("mark_", "technology"); k("nano", "technology"); k("circuit", "technology"); k("machine", "automation", "technology");
        k("mjolnir", "lightning", "heavy_impact", "throwable_return", "flight"); k("stormbreaker", "lightning", "heavy_impact", "throwable_return");
        k("hammer", "heavy_impact", "melee_power"); k("lightning", "lightning"); k("thunder", "lightning", "weather_control");
        k("storm", "weather_control", "lightning"); k("asgard", "magic", "durability");
        k("shield", "shield_defense"); k("vibranium", "durability", "shield_defense"); k("boomerang", "throwable_return");
        k("serum", "strength", "regeneration"); k("super_soldier", "strength", "speed", "durability");
        k("hulk", "strength", "heavy_impact", "transformation", "jump"); k("gamma", "gamma", "strength"); k("smash", "heavy_impact");
        k("widow", "stealth", "stun"); k("bite", "stun"); k("taser", "stun"); k("stun", "stun"); k("baton", "melee_power", "agility");
        k("stealth", "stealth"); k("cloak", "invisibility", "stealth"); k("invisib", "invisibility", "stealth");
        k("grappl", "grappling"); k("grapple", "grappling"); k("hook", "grappling"); k("rope", "grappling");
        k("arrow", "ranged_precision"); k("bow", "ranged_precision", "precision"); k("quiver", "ranged_precision");
        k("explosive", "explosives"); k("bomb", "explosives"); k("grenade", "explosives"); k("missile", "explosives", "technology");
        k("teleport", "teleport"); k("portal", "teleport"); k("magic", "magic"); k("spell", "magic"); k("wand", "magic"); k("staff", "magic");
        k("rune", "magic"); k("mana", "magic"); k("heal", "healing"); k("regen", "regeneration"); k("speed", "speed"); k("swift", "speed");
        k("boots", "agility"); k("spring", "jump"); k("jump", "jump"); k("transform", "transformation"); k("suit", "technology");
        k("helmet_hud", "precision"); k("scope", "precision"); k("sniper", "precision", "ranged_precision");
    }
    private static void k(String kw, String... a) { KEYWORDS.put(kw, List.of(a)); }

    /** Keyword inference over arbitrary text. Returns abilities found (unverified). */
    public static Map<String, String> inferFromText(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null) return out;
        String t = text.toLowerCase(Locale.ROOT).replace(' ', '_');
        for (var e : KEYWORDS.entrySet()) {
            if (t.contains(e.getKey())) for (String a : e.getValue()) out.putIfAbsent(a, e.getKey());
        }
        return out;
    }
}

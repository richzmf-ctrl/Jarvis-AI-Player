package com.zmf.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zmf.ai.itemdna.EnchantmentRecord;
import com.zmf.ai.itemdna.EquipSlot;
import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.itemdna.ItemRecord;
import com.zmf.ai.itemdna.RecipeKind;
import com.zmf.ai.itemdna.RecipeRecord;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Builds an ItemDNA knowledge base from the official Minecraft 26.4 client jar's data pack
 * (recipes + item tags), the same information the in-game adapter reads from the live
 * RecipeManager. Item attributes that live in code (damage/armor) come from a small table of
 * documented vanilla values. The jar is never committed or redistributed.
 */
public final class VanillaData {
    private VanillaData() {}

    public static Path jar() {
        String p = System.getenv("ZMF_MC_JAR");
        if (p == null) p = System.getProperty("zmf.mcjar", "/opt/mc/client.jar");
        Path path = Path.of(p);
        return Files.isRegularFile(path) ? path : null;
    }

    private static ItemKnowledgeBase cached;

    public static synchronized ItemKnowledgeBase kb() throws IOException {
        if (cached != null) return cached;
        Path jar = jar();
        if (jar == null) return null;
        ItemKnowledgeBase kb = new ItemKnowledgeBase();
        Map<String, List<String>> rawTags = new HashMap<>();
        List<JsonObject> recipes = new ArrayList<>();
        List<String> recipeIds = new ArrayList<>();
        Set<String> itemIds = new LinkedHashSet<>();
        try (ZipFile z = new ZipFile(jar.toFile())) {
            for (var en = z.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                if (n.startsWith("data/minecraft/tags/item/") && n.endsWith(".json")) {
                    JsonObject o = read(z, e);
                    List<String> vals = new ArrayList<>();
                    for (JsonElement v : o.getAsJsonArray("values")) vals.add(v.isJsonObject() ? v.getAsJsonObject().get("id").getAsString() : v.getAsString());
                    rawTags.put("minecraft:" + n.substring("data/minecraft/tags/item/".length(), n.length() - 5), vals);
                } else if (n.startsWith("data/minecraft/recipe/") && n.endsWith(".json")) {
                    recipes.add(read(z, e));
                    recipeIds.add("minecraft:" + n.substring("data/minecraft/recipe/".length(), n.length() - 5));
                } else if (n.startsWith("assets/minecraft/items/") && n.endsWith(".json")) {
                    itemIds.add("minecraft:" + n.substring("assets/minecraft/items/".length(), n.length() - 5));
                }
            }
        }
        Map<String, List<String>> tags = new HashMap<>();
        for (String t : rawTags.keySet()) tags.put(t, expand(t, rawTags, new LinkedHashSet<>()));
        for (String id : itemIds) {
            ItemRecord r = new ItemRecord(id);
            r.modName = "Minecraft";
            for (var t : tags.entrySet()) if (t.getValue().contains(id)) r.tags.add(t.getKey());
            Stats.apply(r);
            kb.addItem(r);
        }
        for (int i = 0; i < recipes.size(); i++) {
            RecipeRecord rr = convert(recipeIds.get(i), recipes.get(i), tags);
            if (rr != null) kb.addRecipe(rr);
        }
        try (InputStream in = VanillaData.class.getClassLoader().getResourceAsStream("zmf/gather_rules.json")) {
            kb.loadGatherRules(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        for (String[] e : new String[][]{{"minecraft:channeling", "1"}, {"minecraft:riptide", "3"}, {"minecraft:loyalty", "3"}, {"minecraft:protection", "4"}, {"minecraft:sharpness", "5"}, {"minecraft:feather_falling", "4"}})
            kb.addEnchantment(new EnchantmentRecord(e[0], Integer.parseInt(e[1])));
        com.zmf.ai.itemdna.SpecialRecipes.addMissing(kb);
        kb.analyzeAll();
        cached = kb;
        return kb;
    }

    private static List<String> expand(String tag, Map<String, List<String>> raw, Set<String> seen) {
        List<String> out = new ArrayList<>();
        if (!seen.add(tag)) return out;
        for (String v : raw.getOrDefault(tag, List.of())) {
            if (v.startsWith("#")) out.addAll(expand(v.substring(1), raw, seen));
            else out.add(v);
        }
        return out;
    }

    private static JsonObject read(ZipFile z, ZipEntry e) throws IOException {
        try (InputStream in = z.getInputStream(e)) { return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject(); }
    }

    static List<String> ingredient(JsonElement el, Map<String, List<String>> tags) {
        List<String> out = new ArrayList<>();
        if (el == null) return out;
        if (el.isJsonArray()) { for (JsonElement x : el.getAsJsonArray()) out.addAll(ingredient(x, tags)); return out; }
        String s = el.isJsonObject() ? (el.getAsJsonObject().has("item") ? el.getAsJsonObject().get("item").getAsString() : "#" + el.getAsJsonObject().get("tag").getAsString()) : el.getAsString();
        if (s.startsWith("#")) out.addAll(tags.getOrDefault(s.substring(1), List.of()));
        else out.add(s);
        return out;
    }

    static RecipeRecord convert(String id, JsonObject o, Map<String, List<String>> tags) {
        String type = o.get("type").getAsString();
        if (!o.has("result")) return null;
        JsonElement res = o.get("result");
        if (res.isJsonObject() && !res.getAsJsonObject().has("id")) return null; // special recipe (map cloning etc.)
        String result = res.isJsonObject() ? res.getAsJsonObject().get("id").getAsString() : res.getAsString();
        int count = res.isJsonObject() && res.getAsJsonObject().has("count") ? res.getAsJsonObject().get("count").getAsInt() : 1;
        List<List<String>> ing = new ArrayList<>();
        switch (type) {
            case "minecraft:crafting_shaped" -> {
                JsonArray pat = o.getAsJsonArray("pattern");
                JsonObject key = o.getAsJsonObject("key");
                int w = 0;
                for (JsonElement row : pat) {
                    String r = row.getAsString();
                    w = Math.max(w, r.length());
                    for (char c : r.toCharArray()) if (c != ' ') ing.add(ingredient(key.get(String.valueOf(c)), tags));
                }
                return new RecipeRecord(id, RecipeKind.CRAFTING, result, count, ing, w, pat.size());
            }
            case "minecraft:crafting_shapeless" -> {
                for (JsonElement x : o.getAsJsonArray("ingredients")) ing.add(ingredient(x, tags));
                return new RecipeRecord(id, RecipeKind.CRAFTING, result, count, ing, 0, 0);
            }
            case "minecraft:smelting", "minecraft:blasting", "minecraft:smoking" -> {
                ing.add(ingredient(o.get("ingredient"), tags));
                RecipeRecord r = new RecipeRecord(id, type.endsWith("smelting") ? RecipeKind.SMELTING : type.endsWith("blasting") ? RecipeKind.BLASTING : RecipeKind.SMOKING, result, count, ing, 1, 1);
                r.cookTime = o.has("cookingtime") ? o.get("cookingtime").getAsInt() : 200;
                return r;
            }
            case "minecraft:smithing_transform" -> {
                ing.add(ingredient(o.get("template"), tags));
                ing.add(ingredient(o.get("base"), tags));
                ing.add(ingredient(o.get("addition"), tags));
                return new RecipeRecord(id, RecipeKind.SMITHING, result, count, ing, 3, 1);
            }
            default -> { return null; }
        }
    }

    /** Documented vanilla combat/armor stats (these live in code, not in the data pack). */
    static final class Stats {
        static void apply(ItemRecord r) {
            String p = r.path();
            String[] mats = {"wooden", "stone", "copper", "iron", "golden", "diamond", "netherite"};
            double[] sword = {3, 4, 4, 5, 3, 6, 7};
            double[] axe = {6, 8, 8, 8, 6, 8, 9};
            double[] axeSpd = {-3.2, -3.2, -3.2, -3.1, -3.0, -3.0, -3.0};
            for (int i = 0; i < mats.length; i++) {
                if (p.equals(mats[i] + "_sword")) { r.attributes.put("attack_damage", sword[i]); r.attributes.put("attack_speed", -2.4); r.maxStack = 1; r.equipSlot = EquipSlot.MAINHAND; }
                if (p.equals(mats[i] + "_axe")) { r.attributes.put("attack_damage", axe[i]); r.attributes.put("attack_speed", axeSpd[i]); r.maxStack = 1; r.equipSlot = EquipSlot.MAINHAND; }
                if (p.equals(mats[i] + "_pickaxe") || p.equals(mats[i] + "_shovel") || p.equals(mats[i] + "_hoe")) { r.attributes.put("attack_damage", 1.0 + i * 0.5); r.maxStack = 1; }
            }
            if (p.equals("mace")) { r.attributes.put("attack_damage", 5.0); r.attributes.put("attack_speed", -3.4); r.maxStack = 1; }
            if (p.equals("trident")) { r.attributes.put("attack_damage", 8.0); r.attributes.put("attack_speed", -2.9); r.maxStack = 1; }
            if (p.equals("bow") || p.equals("crossbow")) { r.attributes.put("zmf:ranged", 1.0); r.maxStack = 1; }
            if (p.equals("shield") || p.equals("elytra")) r.maxStack = 1;
            if (p.equals("elytra")) r.equipSlot = EquipSlot.CHEST;
            String[] armorMats = {"leather", "chainmail", "copper", "iron", "golden", "diamond", "netherite", "turtle"};
            double[][] armor = {{1, 3, 2, 1}, {2, 5, 4, 1}, {2, 4, 3, 1}, {2, 6, 5, 2}, {2, 5, 3, 1}, {3, 8, 6, 3}, {3, 8, 6, 3}, {2, 0, 0, 0}};
            double[] tough = {0, 0, 0, 0, 0, 2, 3, 0};
            String[] pieces = {"helmet", "chestplate", "leggings", "boots"};
            EquipSlot[] slots = {EquipSlot.HEAD, EquipSlot.CHEST, EquipSlot.LEGS, EquipSlot.FEET};
            for (int i = 0; i < armorMats.length; i++) for (int j = 0; j < 4; j++) {
                if (p.equals(armorMats[i] + "_" + pieces[j]) && armor[i][j] > 0) {
                    r.attributes.put("armor", armor[i][j]);
                    if (tough[i] > 0) r.attributes.put("armor_toughness", tough[i]);
                    if (armorMats[i].equals("netherite")) r.attributes.put("knockback_resistance", 0.1);
                    r.equipSlot = slots[j]; r.maxStack = 1;
                }
            }
            Map<String, int[]> food = Map.of("minecraft:cooked_beef", new int[]{8}, "minecraft:bread", new int[]{5}, "minecraft:apple", new int[]{4},
                    "minecraft:cooked_porkchop", new int[]{8}, "minecraft:carrot", new int[]{3}, "minecraft:baked_potato", new int[]{5}, "minecraft:cooked_chicken", new int[]{6});
            if (food.containsKey(r.id)) r.nutrition = food.get(r.id)[0];
            if (p.equals("golden_apple")) { r.nutrition = 4; r.effects.add("minecraft:regeneration"); r.effects.add("minecraft:absorption"); }
            if (p.endsWith("_log") || p.endsWith("_planks") || p.endsWith("_block") || p.equals("cobblestone") || p.equals("stone") || p.equals("dirt") || p.contains("glass")
                    || p.equals("crafting_table") || p.equals("furnace") || p.equals("chest") || p.equals("smithing_table") || p.endsWith("_bricks") || p.endsWith("_concrete")) r.isBlockItem = true;
        }
    }
}

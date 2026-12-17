package com.zmf.ai.itemdna;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.Reader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The searchable ItemDNA database for one game session. Built from the live registries by
 * the platform adapter, and rebuilt whenever ModDNA reports a mod-set change.
 */
public final class ItemKnowledgeBase {
    private final Map<String, ItemRecord> items = new LinkedHashMap<>();
    private final Map<String, List<RecipeRecord>> recipesByResult = new HashMap<>();
    private final Map<String, RecipeRecord> recipesById = new HashMap<>();
    private final Map<String, List<GatherRule>> gatherByItem = new HashMap<>();
    private final Map<String, EnchantmentRecord> enchantments = new LinkedHashMap<>();
    private long builtAt;
    private String sourceFingerprint = "";

    public void addItem(ItemRecord r) { items.put(r.id, r); }
    public void addRecipe(RecipeRecord r) {
        if (r.result == null) return;
        recipesById.put(r.id, r);
        recipesByResult.computeIfAbsent(r.result, k -> new ArrayList<>()).add(r);
    }
    public void addGatherRule(GatherRule g) { gatherByItem.computeIfAbsent(g.item, k -> new ArrayList<>()).add(g); }
    public void addEnchantment(EnchantmentRecord e) {
        List<String> a = Abilities.ENCHANT_ABILITIES.get(e.id);
        if (a != null) e.abilities.addAll(a);
        enchantments.put(e.id, e);
    }

    public void loadGatherRules(Reader json) {
        List<GatherRule> rules = new Gson().fromJson(json, new TypeToken<List<GatherRule>>() {}.getType());
        if (rules != null) rules.forEach(this::addGatherRule);
    }

    /** Runs ItemAnalyzer over every item. Call after all items/recipes/rules are added. */
    public void analyzeAll() {
        for (ItemRecord r : items.values()) ItemAnalyzer.analyze(r, this);
        builtAt = System.currentTimeMillis();
    }

    public ItemRecord item(String id) { return items.get(id); }
    public Collection<ItemRecord> items() { return items.values(); }
    public int size() { return items.size(); }
    public List<RecipeRecord> recipesFor(String result) { return recipesByResult.getOrDefault(result, List.of()); }
    public RecipeRecord recipe(String id) { return recipesById.get(id); }
    public int recipeCount() { return recipesById.size(); }
    public List<GatherRule> gatherRulesFor(String item) { return gatherByItem.getOrDefault(item, List.of()); }
    public Collection<EnchantmentRecord> enchantments() { return enchantments.values(); }
    public EnchantmentRecord enchantment(String id) { return enchantments.get(id); }
    public long builtAt() { return builtAt; }
    public String sourceFingerprint() { return sourceFingerprint; }
    public void setSourceFingerprint(String f) { sourceFingerprint = f; }

    public List<ItemRecord> withAbility(String ability) {
        return items.values().stream().filter(r -> r.hasAbility(ability)).collect(Collectors.toList());
    }

    public List<ItemRecord> byCategory(ItemCategory c) {
        return items.values().stream().filter(r -> r.category == c).collect(Collectors.toList());
    }

    public List<ItemRecord> fromNamespace(String ns) {
        return items.values().stream().filter(r -> ns.equals(r.namespace)).collect(Collectors.toList());
    }

    /** Free-text search over id, display name, mod, function, abilities and description. */
    public List<ItemRecord> search(String query, int limit) {
        String[] terms = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        Map<ItemRecord, Integer> score = new HashMap<>();
        for (ItemRecord r : items.values()) {
            String hay = (r.id + " " + r.displayName + " " + r.modName + " " + r.function + " " + r.category + " "
                    + String.join(" ", r.abilities.keySet()) + " " + String.join(" ", r.description)).toLowerCase(Locale.ROOT).replace('_', ' ');
            int s = 0;
            for (String t : terms) {
                if (t.isEmpty()) continue;
                String tt = t.replace('_', ' ');
                if (hay.contains(tt)) s += 2;
                if (r.displayName != null && r.displayName.toLowerCase(Locale.ROOT).equals(query.toLowerCase(Locale.ROOT).trim())) s += 10;
                if (r.path().equals(t)) s += 8;
            }
            if (s > 0) score.put(r, s);
        }
        return score.entrySet().stream()
                .sorted(Map.Entry.<ItemRecord, Integer>comparingByValue().reversed().thenComparing(e -> e.getKey().id))
                .limit(limit).map(Map.Entry::getKey).collect(Collectors.toList());
    }

    /** Resolve a user phrase ("iron pickaxe", "netherite_sword", "minecraft:elytra") to an item id. */
    public String resolveItem(String phrase) {
        String p = phrase.toLowerCase(Locale.ROOT).trim();
        if (items.containsKey(p)) return p;
        String underscored = p.replace(' ', '_');
        if (items.containsKey("minecraft:" + underscored)) return "minecraft:" + underscored;
        // singular forms
        if (underscored.endsWith("s") && items.containsKey("minecraft:" + underscored.substring(0, underscored.length() - 1)))
            return "minecraft:" + underscored.substring(0, underscored.length() - 1);
        for (ItemRecord r : items.values()) {
            if (r.path().equals(underscored)) return r.id;
            if (r.displayName != null && r.displayName.equalsIgnoreCase(p)) return r.id;
        }
        List<ItemRecord> s = search(p, 1);
        return s.isEmpty() ? null : s.get(0).id;
    }

    public List<ItemRecord> topBy(ItemCategory c, Comparator<ItemRecord> cmp, int n) {
        return items.values().stream().filter(r -> r.category == c).sorted(cmp.reversed()).limit(n).collect(Collectors.toList());
    }
}

package com.zmf.ai.itemdna;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * One entry of the ZMF ItemDNA knowledge database. Raw fields are filled from the active
 * game registry by the platform adapter; derived fields are filled by {@link ItemAnalyzer}.
 */
public final class ItemRecord {
    // ---- raw registry data ----
    public String id;
    public String displayName;
    public String namespace;
    public String modName;
    public Map<String, Double> attributes = new TreeMap<>();
    public Set<String> tags = new TreeSet<>();
    public List<String> description = new ArrayList<>();
    public List<String> effects = new ArrayList<>();
    public int maxDurability;
    public int maxStack = 64;
    public int nutrition;
    public float saturation;
    public boolean enchantable;
    public boolean isBlockItem;
    public EquipSlot equipSlot = EquipSlot.NONE;

    // ---- derived by ItemAnalyzer ----
    public ItemCategory category = ItemCategory.UNKNOWN;
    public String function = "";
    public double combat;
    public double defense;
    public double mobility;
    /** ability tag -> verified? (false = inferred only, must be confirmed by an adapter or safe test) */
    public Map<String, Boolean> abilities = new LinkedHashMap<>();
    public List<String> craftedFrom = new ArrayList<>();
    public String acquisition = "unknown";
    public List<String> heroUses = new ArrayList<>();
    public List<String> notes = new ArrayList<>();

    public ItemRecord() {}
    public ItemRecord(String id) {
        this.id = id;
        int c = id.indexOf(':');
        this.namespace = c > 0 ? id.substring(0, c) : "minecraft";
        this.displayName = id.substring(c + 1).replace('_', ' ');
    }

    public double attr(String key) { return attributes.getOrDefault(key, 0.0); }
    public boolean isVanilla() { return "minecraft".equals(namespace); }
    public boolean hasAbility(String a) { return abilities.containsKey(a); }
    public boolean hasVerifiedAbility(String a) { return Boolean.TRUE.equals(abilities.get(a)); }
    public String path() { int c = id.indexOf(':'); return c >= 0 ? id.substring(c + 1) : id; }

    @Override public String toString() { return id + " [" + category + "]"; }
}

package com.zmf.ai.itemdna;

import java.util.Set;
import java.util.TreeSet;

public final class EnchantmentRecord {
    public String id;
    public int maxLevel = 1;
    /** Item ids the enchantment can be applied to (expanded from its supported-items tag). */
    public Set<String> supportedItems = new TreeSet<>();
    /** Enchantment ids that cannot coexist with this one (from the registry's exclusive set). */
    public Set<String> exclusiveWith = new TreeSet<>();
    public Set<String> abilities = new TreeSet<>();

    public EnchantmentRecord() {}
    public EnchantmentRecord(String id, int maxLevel) { this.id = id; this.maxLevel = maxLevel; }
}

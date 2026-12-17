package com.zmf.ai.moddna;

import com.zmf.ai.itemdna.ItemRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Holds adapters and applies the matching ones to every item of each installed mod. */
public final class ModAdapterRegistry {
    private final List<ModAdapter> adapters = new ArrayList<>();

    public ModAdapterRegistry() { adapters.add(new CommonTagsAdapter()); }

    public void register(ModAdapter a) { adapters.add(a); }
    public List<ModAdapter> adapters() { return adapters; }

    public int apply(Map<String, ModInfo> modsByNamespace, Iterable<ItemRecord> items) {
        int n = 0;
        for (ItemRecord r : items) {
            ModInfo mod = modsByNamespace.get(r.namespace);
            for (ModAdapter a : adapters) {
                if (a instanceof CommonTagsAdapter || (mod != null && a.appliesTo(mod))) { a.enrich(r); n++; }
            }
        }
        return n;
    }

    /**
     * Uses the shared "c:" convention tags that Fabric/NeoForge mods publish. Tags are real
     * registry data, so the derived facts count as verified.
     */
    static final class CommonTagsAdapter implements ModAdapter {
        public String id() { return "common-tags"; }
        public boolean appliesTo(ModInfo mod) { return true; }
        public void enrich(ItemRecord r) {
            for (String t : new java.util.ArrayList<>(r.tags)) {
                switch (t) {
                    case "c:tools/bow", "c:tools/crossbow", "c:tools/ranged_weapon" -> r.attributes.put("zmf:ranged", 1.0);
                    case "c:tools/shield" -> r.tags.add("c:shields");
                    case "c:foods", "c:foods/food_poisoning" -> {}
                    default -> {}
                }
            }
        }
    }
}

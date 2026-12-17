package com.zmf.ai.moddna;

import com.zmf.ai.itemdna.ItemRecord;

/**
 * Adapter for mods with complex mechanics. An adapter may VERIFY abilities (set them to true
 * in ItemRecord.abilities) only when it reads them from the mod's own API or data - never
 * from guesswork. Platform-specific adapters live in the Fabric mod.
 */
public interface ModAdapter {
    String id();
    boolean appliesTo(ModInfo mod);
    /** Enrich an item record that belongs to this mod. Called before ItemAnalyzer. */
    void enrich(ItemRecord item);
    /** Optional: describe how to activate a special ability (e.g. a keybind), or null. */
    default String activationHint(ItemRecord item) { return null; }
}

package com.zmf.ai.itemdna;

import java.util.ArrayList;
import java.util.List;

/**
 * How a raw resource is obtained directly from the world (mining, harvesting, killing a mob).
 * Bundled for vanilla in zmf/gather_rules.json; adapters may add rules for modded ores.
 */
public final class GatherRule {
    public enum Method { MINE, KILL, HARVEST, FISH, SHEAR, LOOT }

    public String item;
    public Method method = Method.MINE;
    /** Block or entity ids, or tags prefixed with '#'. */
    public List<String> sources = new ArrayList<>();
    /** "pickaxe", "axe", "shovel", "hoe", "sword", "shears" or "" for hand. */
    public String tool = "";
    /** Minimum tool tier (see {@link ToolTiers}); 0 = hand. */
    public int minTier;
    /** Average items dropped per source. */
    public double yield = 1.0;
    /** Rough relative effort per item (blocks to search / time). */
    public double effort = 1.0;
    /** Dimension where the source is found. */
    public String dimension = "minecraft:overworld";
    public String note = "";

    public GatherRule() {}
    public GatherRule(String item, Method m, List<String> sources, String tool, int minTier, double yield, double effort) {
        this.item = item; this.method = m; this.sources = sources; this.tool = tool; this.minTier = minTier; this.yield = yield; this.effort = effort;
    }
}

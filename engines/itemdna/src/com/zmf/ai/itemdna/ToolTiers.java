package com.zmf.ai.itemdna;

import java.util.Map;

/** Tool tier ladder (0 hand, 1 wood/gold, 2 stone, 3 iron/copper, 4 diamond, 5 netherite). */
public final class ToolTiers {
    private ToolTiers() {}

    private static final String[] MATERIALS = {"wooden", "stone", "iron", "diamond", "netherite"};
    private static final Map<String, Integer> TIER = Map.of(
            "wooden", 1, "golden", 1, "stone", 2, "copper", 2, "iron", 3, "diamond", 4, "netherite", 5);

    /** Tier of a tool item id such as minecraft:stone_pickaxe; -1 if not a tiered tool. */
    public static int tierOf(String itemId) {
        String p = itemId.substring(itemId.indexOf(':') + 1);
        int u = p.indexOf('_');
        if (u < 0) return -1;
        Integer t = TIER.get(p.substring(0, u));
        return t == null ? -1 : t;
    }

    /** Tool kind ("pickaxe", "axe", ...) of an item id, or "" if not a tool. */
    public static String kindOf(String itemId) {
        String p = itemId.substring(itemId.indexOf(':') + 1);
        for (String k : new String[]{"pickaxe", "shovel", "hoe", "sword", "axe", "shears"}) {
            if (p.endsWith("_" + k) || p.equals(k)) return k;
        }
        return "";
    }

    /** The cheapest vanilla tool of this kind meeting the tier. */
    public static String cheapest(String kind, int minTier) {
        if (kind.equals("shears")) return "minecraft:shears";
        int idx = Math.max(0, Math.min(MATERIALS.length - 1, minTier - 1));
        if (minTier == 5) idx = 4;
        return "minecraft:" + MATERIALS[idx] + "_" + kind;
    }
}

package com.zmf.ai.actiondna;

/**
 * What the pathfinder needs to know about one block. Produced by the platform adapter from
 * the real block state (collision shape, fluid, tags), so modded blocks work automatically.
 */
public record BlockInfo(String id, boolean solid, boolean passable, boolean water, boolean lava,
                        boolean climbable, boolean dangerous, float hardness, boolean breakable, boolean fallingBlock) {
    public static final BlockInfo AIR = new BlockInfo("minecraft:air", false, true, false, false, false, false, 0, false, false);
    public static final BlockInfo UNLOADED = new BlockInfo("zmf:unloaded", true, false, false, false, false, true, -1, false, false);

    public static BlockInfo solid(String id, float hardness) { return new BlockInfo(id, true, false, false, false, false, false, hardness, hardness >= 0, false); }
    public static BlockInfo waterBlock() { return new BlockInfo("minecraft:water", false, true, true, false, false, false, 100, false, false); }
    public static BlockInfo lavaBlock() { return new BlockInfo("minecraft:lava", false, true, false, true, false, true, 100, false, false); }
    public static BlockInfo ladder() { return new BlockInfo("minecraft:ladder", false, true, false, false, true, false, 0.4f, true, false); }

    public boolean liquid() { return water || lava; }
}

package com.zmf.ai.actiondna;

/** Tunables, driven by the Performance Settings "pathfinding complexity". */
public final class PathSettings {
    public int maxNodes = 20_000;
    public int maxFall = 3;
    public boolean allowBreaking = true;
    public boolean allowPillaring = true;
    public int scaffoldBlocks = 0;
    public double breakCostPerHardness = 4.0;
    public boolean avoidWater = false;

    public static PathSettings forComplexity(int level) {
        PathSettings s = new PathSettings();
        s.maxNodes = switch (Math.max(1, Math.min(3, level))) { case 1 -> 4_000; case 2 -> 20_000; default -> 60_000; };
        return s;
    }
}

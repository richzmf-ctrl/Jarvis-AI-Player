package com.zmf.ai.livingplayer;

/**
 * AI performance profile. Controls how much CPU/memory the AI spends; never changes game
 * speed or mechanics.
 */
public final class PerformanceSettings {
    public enum Mode { EFFICIENCY, BALANCED, ADVANCED, ADAPTIVE }

    public Mode mode = Mode.BALANCED;
    /** Ticks between strategic re-plans (20 ticks = 1 s). */
    public int planningIntervalTicks = 40;
    /** 1 = low, 2 = normal, 3 = high pathfinding node budget. */
    public int pathComplexity = 2;
    public int taskQueueSize = 32;
    public boolean useLocalModel = false;
    /** Render distance recommendation pushed to the game options (chunks); 0 = leave as is. */
    public int renderDistance = 0;
    public int memoryLimitMb = 64;
    public boolean batterySaver = false;
    /** Ticks between environment scans (nearby blocks/entities). */
    public int scanIntervalTicks = 20;

    public static PerformanceSettings preset(Mode m) {
        PerformanceSettings s = new PerformanceSettings();
        s.mode = m;
        switch (m) {
            case EFFICIENCY -> { s.planningIntervalTicks = 100; s.pathComplexity = 1; s.taskQueueSize = 12; s.memoryLimitMb = 24; s.scanIntervalTicks = 60; s.batterySaver = true; }
            case BALANCED -> { s.planningIntervalTicks = 40; s.pathComplexity = 2; s.taskQueueSize = 32; s.memoryLimitMb = 64; s.scanIntervalTicks = 20; }
            case ADVANCED -> { s.planningIntervalTicks = 20; s.pathComplexity = 3; s.taskQueueSize = 64; s.memoryLimitMb = 128; s.scanIntervalTicks = 10; s.useLocalModel = true; }
            case ADAPTIVE -> { s.planningIntervalTicks = 40; s.pathComplexity = 2; s.taskQueueSize = 32; s.memoryLimitMb = 64; s.scanIntervalTicks = 20; }
        }
        return s;
    }

    public PerformanceSettings copy() {
        PerformanceSettings s = new PerformanceSettings();
        s.mode = mode; s.planningIntervalTicks = planningIntervalTicks; s.pathComplexity = pathComplexity;
        s.taskQueueSize = taskQueueSize; s.useLocalModel = useLocalModel; s.renderDistance = renderDistance;
        s.memoryLimitMb = memoryLimitMb; s.batterySaver = batterySaver; s.scanIntervalTicks = scanIntervalTicks;
        return s;
    }
}

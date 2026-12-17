package com.zmf.ai.livingplayer;

/**
 * Adaptive Mode: derives effective AI settings from frame rate, memory pressure, battery and
 * thermal state. Thermal state follows iOS ProcessInfo.ThermalState (0 nominal .. 3 critical).
 */
public final class AdaptiveGovernor {
    public record Conditions(double fps, double freeMemoryFraction, double batteryLevel, boolean charging, int thermalState) {}

    public PerformanceSettings effective(PerformanceSettings user, Conditions c) {
        if (user.mode != PerformanceSettings.Mode.ADAPTIVE) {
            PerformanceSettings s = user.copy();
            if (user.batterySaver && !c.charging() && c.batteryLevel() < 0.2) s.planningIntervalTicks = Math.max(s.planningIntervalTicks, 100);
            return s;
        }
        int pressure = 0;
        if (c.fps() < 20) pressure += 2; else if (c.fps() < 30) pressure += 1;
        if (c.freeMemoryFraction() < 0.10) pressure += 2; else if (c.freeMemoryFraction() < 0.20) pressure += 1;
        if (!c.charging() && c.batteryLevel() < 0.15) pressure += 2; else if (!c.charging() && c.batteryLevel() < 0.30) pressure += 1;
        pressure += Math.max(0, c.thermalState() - 1) * 2;
        PerformanceSettings.Mode tier = pressure >= 3 ? PerformanceSettings.Mode.EFFICIENCY
                : pressure >= 1 ? PerformanceSettings.Mode.BALANCED : PerformanceSettings.Mode.ADVANCED;
        PerformanceSettings s = PerformanceSettings.preset(tier);
        s.mode = PerformanceSettings.Mode.ADAPTIVE;
        if (c.thermalState() >= 2) s.renderDistance = 6;
        // the local model is only ever used if the user allowed it
        s.useLocalModel = s.useLocalModel && user.useLocalModel;
        return s;
    }
}

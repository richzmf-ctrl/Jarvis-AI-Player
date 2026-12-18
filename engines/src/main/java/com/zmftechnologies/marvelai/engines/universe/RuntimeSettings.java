package com.zmftechnologies.marvelai.engines.universe;

/** zmf-marvel/runtime.json — written by the launcher's Performance Center and Settings, read by the runtime at start. */
public final class RuntimeSettings {
	public int maxPopulation = 10;
	/** POTATO, PERFORMANCE, BALANCED, CINEMATIC or HOLLYWOOD_ULTRA. */
	public String performancePreset = "PERFORMANCE";
	public boolean localModelEnabled = false;
	public String localModelUrl = "http://127.0.0.1:8085";
	public int aiSimulationRadius = 0;      // 0 = keep the universe's own rule
	public int aiThinkIntervalTicks = 0;    // 0 = keep the universe's own rule
}

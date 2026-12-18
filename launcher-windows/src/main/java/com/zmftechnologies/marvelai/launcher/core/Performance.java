package com.zmftechnologies.marvelai.launcher.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PerformanceDNA presets. Each preset changes real workloads: the JVM heap given to Minecraft, the game's own
 * video options (render/simulation distance, particles, shadows, FPS cap) and the runtime's effect density, AI
 * population cap and AI think interval. No frame rates are promised: none have been benchmarked on a GT 1030.
 */
public final class Performance {
	public enum Preset {
		POTATO("Potato", 2, 6, 5, 2, false, 60, 3, 96, 20),
		PERFORMANCE("Performance (recommended for GT 1030 / 16 GB)", 3, 8, 6, 1, false, 60, 5, 96, 10),
		BALANCED("Balanced", 4, 10, 8, 1, true, 75, 8, 96, 10),
		CINEMATIC("Cinematic", 5, 12, 8, 0, true, 120, 10, 128, 10),
		HOLLYWOOD_ULTRA("Hollywood Ultra", 6, 16, 10, 0, true, 260, 12, 160, 8);

		public final String label;
		public final int heapGb, renderDistance, simulationDistance, particles, maxFps, maxPopulation, aiRadius, aiThink;
		public final boolean shadows;

		Preset(String label, int heapGb, int render, int sim, int particles, boolean shadows, int maxFps, int maxPopulation, int aiRadius, int aiThink) {
			this.label = label; this.heapGb = heapGb; this.renderDistance = render; this.simulationDistance = sim;
			this.particles = particles; this.shadows = shadows; this.maxFps = maxFps; this.maxPopulation = maxPopulation;
			this.aiRadius = aiRadius; this.aiThink = aiThink;
		}

		public String jvmArgs() {
			return "-Xms1G -Xmx" + heapGb + "G -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=50 -XX:+UnlockExperimentalVMOptions -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20";
		}

		@Override public String toString() { return label; }
	}

	private Performance() {}

	/** Recommends a preset from installed memory (GB); the GT 1030 target machine has 16 GB. */
	public static Preset recommend(long totalRamGb) {
		if (totalRamGb < 6) return Preset.POTATO;
		if (totalRamGb <= 16) return Preset.PERFORMANCE;
		return Preset.BALANCED;
	}

	/** Updates only the keys a preset controls in options.txt; every other option the user set is kept. */
	public static void applyVideoOptions(Path gameDir, Preset p) throws IOException {
		Path f = gameDir.resolve("options.txt");
		Map<String, String> wanted = new LinkedHashMap<>();
		wanted.put("graphicsPreset", "\"custom\"");
		wanted.put("renderDistance", String.valueOf(p.renderDistance));
		wanted.put("simulationDistance", String.valueOf(p.simulationDistance));
		wanted.put("particles", String.valueOf(p.particles));
		wanted.put("entityShadows", String.valueOf(p.shadows));
		wanted.put("maxFps", String.valueOf(p.maxFps));
		List<String> lines = Files.exists(f) ? new ArrayList<>(Files.readAllLines(f, StandardCharsets.UTF_8)) : new ArrayList<>();
		for (int i = 0; i < lines.size(); i++) {
			int c = lines.get(i).indexOf(':');
			if (c <= 0) continue;
			String k = lines.get(i).substring(0, c);
			if (wanted.containsKey(k)) lines.set(i, k + ":" + wanted.remove(k));
		}
		wanted.forEach((k, v) -> lines.add(k + ":" + v));
		Files.createDirectories(gameDir);
		Files.write(f, lines, StandardCharsets.UTF_8);
	}
}

package com.zmftechnologies.marvelai.launcher.core;

import java.io.IOException;

/**
 * Optional free local AI: a llama.cpp server (llama-server) running on this PC. The Marvel runtime only sends it
 * short dialogue prompts; gameplay never depends on it and model output is never executed as code.
 */
public final class LocalAiService {
	private LocalAiService() {}

	public static String probe(String baseUrl) {
		try {
			String body = Net.getString(baseUrl.replaceAll("/+$", "") + "/health");
			return "Reachable: " + (body.length() > 120 ? body.substring(0, 120) + "…" : body);
		} catch (IOException e) {
			return "Not reachable (" + e.getMessage() + "). Gameplay AI keeps working with deterministic dialogue.";
		}
	}
}

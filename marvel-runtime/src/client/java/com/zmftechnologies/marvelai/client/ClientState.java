package com.zmftechnologies.marvelai.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/** Latest Marvel state pushed by the integrated server (ClientState is display-only; the server is authoritative). */
public final class ClientState {
	public static volatile JsonObject json = new JsonObject();
	public static volatile boolean connected;

	public static void update(String raw) {
		json = JsonParser.parseString(raw).getAsJsonObject();
		connected = true;
	}

	public static double num(String k) { return json.has(k) ? json.get(k).getAsDouble() : 0; }
	public static String str(String k) { return json.has(k) ? json.get(k).getAsString() : ""; }

	public static List<String> list(String k) {
		List<String> out = new ArrayList<>();
		if (json.has(k)) json.getAsJsonArray(k).forEach(e -> out.add(e.getAsString()));
		return out;
	}

	public static long cooldown(String id) {
		return json.has("cooldowns") && json.getAsJsonObject("cooldowns").has(id) ? json.getAsJsonObject("cooldowns").get(id).getAsLong() : 0;
	}

	public static JsonArray ai() { return json.has("ai") ? json.getAsJsonArray("ai") : new JsonArray(); }
}

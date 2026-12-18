package com.zmftechnologies.marvelai.engines.language;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Optional, free, local language model via a llama.cpp server running on this PC
 * (one shared CPU process for every character). If it is not running, callers fall back to the
 * deterministic engines; gameplay never waits on it.
 */
public final class LocalModelClient {
	private final URI endpoint;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
	private final AtomicBoolean busy = new AtomicBoolean();
	private volatile long unavailableUntil;

	public LocalModelClient(String baseUrl) { this.endpoint = URI.create(baseUrl.replaceAll("/$", "") + "/completion"); }

	public boolean mayTry() { return !busy.get() && System.currentTimeMillis() > unavailableUntil; }

	/** Runs one bounded completion off-thread. Only one request at a time is allowed (shared inference). */
	public CompletableFuture<Optional<String>> complete(String prompt, int maxTokens) {
		if (!busy.compareAndSet(false, true)) return CompletableFuture.completedFuture(Optional.empty());
		JsonObject body = new JsonObject();
		body.addProperty("prompt", prompt);
		body.addProperty("n_predict", Math.min(maxTokens, 160));
		body.addProperty("temperature", 0.7);
		body.addProperty("cache_prompt", true);
		HttpRequest req = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(20))
				.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
		return http.sendAsync(req, HttpResponse.BodyHandlers.ofString()).handle((resp, err) -> {
			busy.set(false);
			if (err != null || resp.statusCode() != 200) {
				unavailableUntil = System.currentTimeMillis() + 60_000;   // back off for a minute
				return Optional.<String>empty();
			}
			try {
				return Optional.of(JsonParser.parseString(resp.body()).getAsJsonObject().get("content").getAsString().trim());
			} catch (Exception e) { return Optional.<String>empty(); }
		});
	}
}

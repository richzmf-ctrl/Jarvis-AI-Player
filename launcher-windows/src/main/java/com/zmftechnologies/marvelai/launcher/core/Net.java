package com.zmftechnologies.marvelai.launcher.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

/** Small HTTPS helper: JSON fetches and verified downloads (temp file + checksum + atomic move). */
public final class Net {
	private static final HttpClient CLIENT = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
	private static final String UA = "MinecraftMarvelAI-Launcher/" + BuildInfo.VERSION;

	private Net() {}

	public static String getString(String url) throws IOException {
		HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).header("User-Agent", UA).GET().build();
		try {
			HttpResponse<String> r = CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
			if (r.statusCode() / 100 != 2) throw new IOException("HTTP " + r.statusCode() + " for " + url);
			return r.body();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrupted", e);
		}
	}

	public static JsonElement getJson(String url) throws IOException { return JsonParser.parseString(getString(url)); }

	/** Downloads to {@code target}; if {@code sha1} is non-null the file must match it or nothing is written. */
	public static void download(String url, Path target, String sha1) throws IOException {
		Files.createDirectories(target.getParent());
		Path tmp = target.resolveSibling(target.getFileName() + ".part");
		HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(5)).header("User-Agent", UA).GET().build();
		try {
			HttpResponse<InputStream> r = CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
			if (r.statusCode() / 100 != 2) throw new IOException("HTTP " + r.statusCode() + " for " + url);
			try (InputStream in = r.body()) { Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING); }
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrupted", e);
		}
		if (sha1 != null && !sha1.equalsIgnoreCase(hash(tmp, "SHA-1"))) {
			Files.deleteIfExists(tmp);
			throw new IOException("Checksum mismatch for " + url);
		}
		Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	public static String hash(Path file, String algorithm) throws IOException {
		try (InputStream in = Files.newInputStream(file)) {
			MessageDigest md = MessageDigest.getInstance(algorithm);
			byte[] buf = new byte[65536];
			for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
			return HexFormat.of().formatHex(md.digest());
		} catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}
}

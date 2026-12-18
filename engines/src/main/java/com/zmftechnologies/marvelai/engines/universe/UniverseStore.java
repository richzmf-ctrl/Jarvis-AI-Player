package com.zmftechnologies.marvelai.engines.universe;

import com.google.gson.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.List;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Optional;

/**
 * ZMF MemoryDNA persistence: versioned JSON, SHA-256 corruption detection, atomic replace,
 * rotating backups and forward-only schema migration. Never silently discards a save:
 * unreadable files are quarantined, not deleted.
 */
public final class UniverseStore {
	public static final String FILE = "universe.json";
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private final Path dir;
	private final int backups;

	public record LoadResult(UniverseState state, boolean recoveredFromBackup, boolean migrated, String message) {}

	public UniverseStore(Path dir, int backups) {
		this.dir = dir;
		this.backups = Math.max(1, backups);
	}

	public Path file() { return dir.resolve(FILE); }

	public synchronized void save(UniverseState state) throws IOException {
		Files.createDirectories(dir);
		String payload = GSON.toJson(state);
		JsonObject wrapper = new JsonObject();
		wrapper.addProperty("format", "zmf-universe");
		wrapper.addProperty("schema", UniverseState.SCHEMA);
		wrapper.addProperty("sha256", sha256(payload));
		wrapper.add("payload", JsonParser.parseString(payload));
		Path tmp = dir.resolve(FILE + ".tmp");
		Files.writeString(tmp, GSON.toJson(wrapper), StandardCharsets.UTF_8);
		rotateBackups();
		try {
			Files.move(tmp, file(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(tmp, file(), StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private void rotateBackups() throws IOException {
		if (!Files.exists(file())) return;
		for (int i = backups - 1; i >= 1; i--) {
			Path from = dir.resolve(FILE + ".bak" + i);
			if (Files.exists(from)) Files.move(from, dir.resolve(FILE + ".bak" + (i + 1)), StandardCopyOption.REPLACE_EXISTING);
		}
		Files.copy(file(), dir.resolve(FILE + ".bak1"), StandardCopyOption.REPLACE_EXISTING);
	}

	/** Loads the universe, falling back to the newest valid backup. Empty if none exists. */
	public synchronized Optional<LoadResult> load() throws IOException {
		if (!Files.exists(file())) return Optional.empty();
		try {
			Parsed p = parse(Files.readString(file(), StandardCharsets.UTF_8));
			return Optional.of(new LoadResult(p.state, false, p.migrated, p.migrated ? "Migrated save to schema " + UniverseState.SCHEMA : "OK"));
		} catch (Exception primaryFailure) {
			Path quarantine = dir.resolve(FILE + ".corrupt-" + System.currentTimeMillis());
			Files.copy(file(), quarantine, StandardCopyOption.REPLACE_EXISTING);
			for (int i = 1; i <= backups; i++) {
				Path b = dir.resolve(FILE + ".bak" + i);
				if (!Files.exists(b)) continue;
				try {
					Parsed p = parse(Files.readString(b, StandardCharsets.UTF_8));
					return Optional.of(new LoadResult(p.state, true, p.migrated,
							"Primary save was damaged (" + primaryFailure.getMessage() + "); restored backup " + i + ", original kept at " + quarantine.getFileName()));
				} catch (Exception ignored) { }
			}
			throw new IOException("Universe save is damaged and no valid backup exists; original kept at " + quarantine, primaryFailure);
		}
	}

	private record Parsed(UniverseState state, boolean migrated) {}

	static Parsed parse(String text) throws IOException {
		JsonObject root = JsonParser.parseString(text).getAsJsonObject();
		JsonObject payload;
		int schema;
		if (root.has("format") && root.has("payload")) {
			payload = root.getAsJsonObject("payload");
			schema = root.get("schema").getAsInt();
			String expected = root.get("sha256").getAsString();
			// Checksum is computed over the canonical pretty-printed payload.
			if (!expected.equals(sha256(GSON.toJson(payload)))) throw new IOException("checksum mismatch");
		} else {
			payload = root;           // schema 1 (V0.1.0) files were bare objects without a wrapper
			schema = 1;
		}
		if (schema > UniverseState.SCHEMA) throw new IOException("save written by a newer version (schema " + schema + ")");
		boolean migrated = false;
		if (schema < 2) { migrateV1toV2(payload); migrated = true; }
		return new Parsed(GSON.fromJson(payload, UniverseState.class), migrated);
	}

	/** V0.1.0 stored cores as a floating "cores" number and powers as "powers". */
	static void migrateV1toV2(JsonObject payload) {
		if (!payload.has("players")) return;
		for (var e : payload.getAsJsonObject("players").entrySet()) {
			JsonObject p = e.getValue().getAsJsonObject();
			if (p.has("cores") && !p.has("coreUnits")) {
				long units = Math.round(p.get("cores").getAsDouble() * com.zmftechnologies.marvelai.engines.economy.CoreLedger.SCALE);
				p.addProperty("coreUnits", units);
				p.addProperty("lifetimeCoreUnits", units);
				p.remove("cores");
			}
			if (p.has("powers") && !p.has("unlockedPowers")) {
				p.add("unlockedPowers", p.get("powers"));
				p.remove("powers");
			}
		}
	}

	static String sha256(String s) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
		} catch (Exception e) { throw new IllegalStateException(e); }
	}

	public static Gson gson() { return GSON; }

	/**
	 * Read-only view used by the launcher (My Universes, Universe History, Character Collection). Unlike
	 * {@link #load()} it never writes, quarantines or migrates anything on disk; a damaged primary file falls back
	 * to the newest readable backup in memory only.
	 */
	public static Optional<UniverseState> peek(Path dir) {
		Path primary = dir.resolve(FILE);
		List<Path> candidates = new ArrayList<>();
		candidates.add(primary);
		for (int i = 1; i <= 10; i++) candidates.add(dir.resolve(FILE + ".bak" + i));
		for (Path c : candidates) {
			if (!Files.isRegularFile(c)) continue;
			try { return Optional.of(parse(Files.readString(c, StandardCharsets.UTF_8)).state); }
			catch (Exception ignored) { }
		}
		return Optional.empty();
	}
}

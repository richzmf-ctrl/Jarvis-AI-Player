package com.zmftechnologies.marvelai.launcher.core;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.zmftechnologies.marvelai.engines.universe.*;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/**
 * Everything the launcher exchanges with the Marvel runtime inside one instance's game directory:
 * zmf-marvel/{next-universe,runtime,request,quickplay}.json, the character library, the skin resource pack and
 * read-only views of each world's universe save. Worlds are never modified or deleted here.
 */
public final class UniverseFiles {
	public static final String SKIN_PACK = "zmf-marvel-skins";
	private static final Gson GSON = UniverseStore.gson();
	private final Path gameDir;

	public UniverseFiles(Path gameDir) { this.gameDir = gameDir; }

	public Path gameDir() { return gameDir; }
	public Path configDir() { return gameDir.resolve("zmf-marvel"); }
	public Path savesDir() { return gameDir.resolve("saves"); }
	public Path charactersDir() { return configDir().resolve("characters"); }

	private void writeJson(Path f, Object o) throws IOException {
		Files.createDirectories(f.getParent());
		Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
		Files.writeString(tmp, GSON.toJson(o), StandardCharsets.UTF_8);
		Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	// ------------------------------------------------------------------ universe creation & requests

	public void writePendingUniverse(PendingUniverse p) throws IOException { writeJson(configDir().resolve("next-universe.json"), p); }

	public Optional<PendingUniverse> pendingUniverse() {
		Path f = configDir().resolve("next-universe.json");
		try { return Files.exists(f) ? Optional.ofNullable(GSON.fromJson(Files.readString(f), PendingUniverse.class)) : Optional.empty(); }
		catch (Exception e) { return Optional.empty(); }
	}

	public void writeRequest(LauncherRequest r) throws IOException { writeJson(configDir().resolve("request.json"), r); }

	public void writeQuickPlay(String action, String world) throws IOException {
		JsonObject o = new JsonObject();
		o.addProperty("action", action);
		if (world != null) o.addProperty("world", world);
		o.addProperty("createdAt", System.currentTimeMillis());
		writeJson(configDir().resolve("quickplay.json"), o);
	}

	public RuntimeSettings runtimeSettings() {
		Path f = configDir().resolve("runtime.json");
		try { if (Files.exists(f)) return GSON.fromJson(Files.readString(f), RuntimeSettings.class); } catch (Exception ignored) { }
		return new RuntimeSettings();
	}

	public void writeRuntimeSettings(RuntimeSettings s) throws IOException { writeJson(configDir().resolve("runtime.json"), s); }

	public void writeRuntimeSettings(Performance.Preset p) throws IOException {
		RuntimeSettings s = runtimeSettings();
		s.performancePreset = p.name();
		s.maxPopulation = p.maxPopulation;
		s.aiSimulationRadius = p.aiRadius;
		s.aiThinkIntervalTicks = p.aiThink;
		writeRuntimeSettings(s);
	}

	// ------------------------------------------------------------------ characters & skins

	public List<CharacterProfile> characters() {
		List<CharacterProfile> out = new ArrayList<>();
		if (!Files.isDirectory(charactersDir())) return out;
		try (Stream<Path> s = Files.list(charactersDir())) {
			for (Path p : s.filter(x -> x.toString().endsWith(".json")).sorted().toList()) {
				try { out.add(GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), CharacterProfile.class)); } catch (Exception ignored) { }
			}
		} catch (IOException ignored) { }
		return out;
	}

	public void saveCharacter(CharacterProfile c) throws IOException {
		List<String> problems = c.validate();
		if (!problems.isEmpty()) throw new IOException(String.join("; ", problems));
		writeJson(charactersDir().resolve(c.id + ".json"), c);
	}

	public void deleteCharacter(CharacterProfile c) throws IOException {
		Files.deleteIfExists(charactersDir().resolve(c.id + ".json"));
	}

	/** Copies a 64x64 (or legacy 64x32) PNG skin into the instance's skin resource pack for this username. */
	public void importSkin(String username, Path png) throws IOException {
		BufferedImage img = ImageIO.read(png.toFile());
		if (img == null) throw new IOException("Not a PNG image");
		if (img.getWidth() != 64 || (img.getHeight() != 64 && img.getHeight() != 32))
			throw new IOException("Skins must be 64x64 (or legacy 64x32) pixels; this image is " + img.getWidth() + "x" + img.getHeight());
		ensureSkinPack();
		String file = username.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "") + ".png";
		Path dst = gameDir.resolve("resourcepacks").resolve(SKIN_PACK).resolve("assets/zmf_marvel/textures/entity/skins").resolve(file);
		Files.createDirectories(dst.getParent());
		Files.copy(png, dst, StandardCopyOption.REPLACE_EXISTING);
	}

	/** Creates the skin pack (pack format 104 = Minecraft 26.4) and enables it in options.txt. */
	public void ensureSkinPack() throws IOException {
		Path pack = gameDir.resolve("resourcepacks").resolve(SKIN_PACK);
		Files.createDirectories(pack.resolve("assets/zmf_marvel/textures/entity/skins"));
		Path meta = pack.resolve("pack.mcmeta");
		if (!Files.exists(meta)) Files.writeString(meta, """
				{
				  "pack": {
				    "description": "Minecraft: Marvel AI — character skins (managed by the launcher)",
				    "min_format": 104,
				    "max_format": 199
				  }
				}
				""", StandardCharsets.UTF_8);
		Path opts = gameDir.resolve("options.txt");
		List<String> lines = Files.exists(opts) ? new ArrayList<>(Files.readAllLines(opts, StandardCharsets.UTF_8)) : new ArrayList<>();
		String entry = "\"file/" + SKIN_PACK + "\"";
		boolean found = false;
		for (int i = 0; i < lines.size(); i++) {
			if (!lines.get(i).startsWith("resourcePacks:")) continue;
			found = true;
			String v = lines.get(i).substring("resourcePacks:".length()).trim();
			if (!v.contains(entry)) {
				v = v.equals("[]") || v.isEmpty() ? "[\"vanilla\"," + entry + "]" : v.substring(0, v.lastIndexOf(']')) + "," + entry + "]";
				lines.set(i, "resourcePacks:" + v);
			}
		}
		if (!found) lines.add("resourcePacks:[\"vanilla\"," + entry + "]");
		Files.write(opts, lines, StandardCharsets.UTF_8);
	}

	// ------------------------------------------------------------------ worlds (read-only)

	public record WorldInfo(String folder, Path dir, long lastModified, Optional<UniverseState> universe) {
		public String displayName() { return universe.map(u -> u.name).orElse(folder); }
	}

	public List<WorldInfo> worlds() {
		List<WorldInfo> out = new ArrayList<>();
		if (!Files.isDirectory(savesDir())) return out;
		try (Stream<Path> s = Files.list(savesDir())) {
			for (Path w : s.filter(Files::isDirectory).toList()) {
				if (!Files.exists(w.resolve("level.dat"))) continue;
				long mod = Files.getLastModifiedTime(w.resolve("level.dat")).toMillis();
				out.add(new WorldInfo(w.getFileName().toString(), w, mod, UniverseStore.peek(w.resolve("zmf_marvel"))));
			}
		} catch (IOException ignored) { }
		out.sort(Comparator.comparingLong(WorldInfo::lastModified).reversed());
		return out;
	}

	public Optional<WorldInfo> latestUniverse() {
		return worlds().stream().filter(w -> w.universe().isPresent()).findFirst();
	}
}

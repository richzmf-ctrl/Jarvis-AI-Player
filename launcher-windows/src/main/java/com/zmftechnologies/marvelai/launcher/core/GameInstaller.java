package com.zmftechnologies.marvelai.launcher.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Installs a Marvel AI instance through the supported, legitimate path:
 * <ol>
 *   <li>Fabric's own profile JSON (from meta.fabricmc.net) is added to the official launcher's versions folder.
 *       It inherits the vanilla version, which the official Minecraft Launcher downloads from Mojang after the
 *       user signs in with their Microsoft account. No Minecraft files are bundled or redistributed.</li>
 *   <li>A launcher profile "Minecraft: Marvel AI" pointing at a dedicated game directory is added to
 *       launcher_profiles.json (a backup of the original file is kept).</li>
 *   <li>The Marvel runtime and Fabric API are copied into that game directory's mods folder.</li>
 * </ol>
 */
public final class GameInstaller {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	public static final String PROFILE_KEY_PREFIX = "zmf-marvel-ai-";

	private final AppPaths paths;
	private final Consumer<String> log;

	public GameInstaller(AppPaths paths, Consumer<String> log) { this.paths = paths; this.log = log; }

	public static String fabricVersionId(String loader, String mc) { return "fabric-loader-" + loader + "-" + mc; }

	public record Result(String versionId, Path gameDir, List<String> mods) {}

	public Result install(String instance, String mc, String loader, String fabricApi, Performance.Preset preset) throws IOException {
		Path mcDir = paths.minecraftDir;
		if (!Files.isDirectory(mcDir))
			throw new IOException("The official Minecraft Launcher folder was not found at " + mcDir
					+ ". Install the Minecraft Launcher from minecraft.net, open it once and sign in with your Microsoft account, then try again.");
		String id = fabricVersionId(loader, mc);
		Path vdir = mcDir.resolve("versions").resolve(id);
		Path json = vdir.resolve(id + ".json");
		if (!Files.exists(json)) {
			log.accept("Fetching Fabric Loader " + loader + " profile for Minecraft " + mc + "…");
			String profile = Net.getString(VersionService.FABRIC_META + "/versions/loader/" + mc + "/" + loader + "/profile/json");
			JsonObject o = JsonParser.parseString(profile).getAsJsonObject();
			if (!id.equals(o.get("id").getAsString())) throw new IOException("Unexpected Fabric profile id " + o.get("id"));
			Files.createDirectories(vdir);
			Files.writeString(json, profile, StandardCharsets.UTF_8);
			// The official launcher expects a jar next to the json; Fabric's installer writes an empty one too.
			Path jar = vdir.resolve(id + ".jar");
			if (!Files.exists(jar)) Files.createFile(jar);
		} else log.accept("Fabric profile " + id + " already installed.");

		Path gameDir = paths.instanceDir(instance);
		Path mods = gameDir.resolve("mods");
		Files.createDirectories(mods);
		List<String> installed = new ArrayList<>();
		installed.add(installRuntime(mods));
		installed.add(installFabricApi(mods, fabricApi));

		writeProfile(instance, id, gameDir, preset);
		UniverseFiles files = new UniverseFiles(gameDir);
		files.writeRuntimeSettings(preset);
		Performance.applyVideoOptions(gameDir, preset);
		files.ensureSkinPack();
		log.accept("Installed profile \"" + profileName(instance) + "\" → " + gameDir);
		return new Result(id, gameDir, installed);
	}

	private String installRuntime(Path mods) throws IOException {
		Path src = findBundled("ZMF-Marvel-Runtime-");
		if (src == null) throw new IOException("ZMF-Marvel-Runtime jar is missing from " + paths.bundledModsDir() + " — reinstall Minecraft: Marvel AI.");
		try (Stream<Path> s = Files.list(mods)) {          // replace older runtime versions, keep everything else
			for (Path p : s.toList()) {
				String n = p.getFileName().toString();
				if (n.startsWith("ZMF-Marvel-Runtime-") && !n.equals(src.getFileName().toString())) Files.delete(p);
			}
		}
		Files.copy(src, mods.resolve(src.getFileName()), StandardCopyOption.REPLACE_EXISTING);
		log.accept("Installed " + src.getFileName());
		return src.getFileName().toString();
	}

	private String installFabricApi(Path mods, String version) throws IOException {
		String name = "fabric-api-" + version + ".jar";
		try (Stream<Path> s = Files.list(mods)) {
			for (Path p : s.toList()) {
				String n = p.getFileName().toString();
				if (n.startsWith("fabric-api-") && n.endsWith(".jar") && !n.equals(name)) Files.delete(p);
			}
		}
		Path target = mods.resolve(name);
		if (Files.exists(target)) return name;
		Path bundled = paths.bundledModsDir().resolve(name);
		if (Files.exists(bundled)) {
			Files.copy(bundled, target);
			log.accept("Installed bundled " + name);
			return name;
		}
		String base = "https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/" + enc(version) + "/fabric-api-" + enc(version) + ".jar";
		log.accept("Downloading " + name + " from maven.fabricmc.net…");
		String sha1 = Net.getString(base + ".sha1").trim();
		Net.download(base, target, sha1);
		return name;
	}

	private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

	private Path findBundled(String prefix) throws IOException {
		Path dir = paths.bundledModsDir();
		if (!Files.isDirectory(dir)) return null;
		try (Stream<Path> s = Files.list(dir)) {
			return s.filter(p -> p.getFileName().toString().startsWith(prefix) && p.toString().endsWith(".jar")).findFirst().orElse(null);
		}
	}

	public static String profileName(String instance) {
		return "default".equals(instance) ? "Minecraft: Marvel AI" : "Minecraft: Marvel AI — " + instance;
	}

	void writeProfile(String instance, String versionId, Path gameDir, Performance.Preset preset) throws IOException {
		Path f = paths.minecraftDir.resolve("launcher_profiles.json");
		JsonObject root;
		if (Files.exists(f)) {
			Files.copy(f, f.resolveSibling("launcher_profiles.json.marvel-ai-backup"), StandardCopyOption.REPLACE_EXISTING);
			root = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
		} else {
			root = new JsonObject();
			root.add("settings", new JsonObject());
			root.addProperty("version", 3);
		}
		if (!root.has("profiles")) root.add("profiles", new JsonObject());
		JsonObject profiles = root.getAsJsonObject("profiles");
		String key = PROFILE_KEY_PREFIX + instance;
		JsonObject p = profiles.has(key) ? profiles.getAsJsonObject(key) : new JsonObject();
		String now = Instant.now().toString();
		if (!p.has("created")) p.addProperty("created", now);
		p.addProperty("lastUsed", now);
		p.addProperty("name", profileName(instance));
		p.addProperty("type", "custom");
		p.addProperty("lastVersionId", versionId);
		p.addProperty("gameDir", gameDir.toAbsolutePath().toString());
		p.addProperty("javaArgs", preset.jvmArgs());
		String icon = iconDataUri();
		if (icon != null) p.addProperty("icon", icon);
		profiles.add(key, p);
		Path tmp = f.resolveSibling("launcher_profiles.json.tmp");
		Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
		Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	private String iconDataUri() {
		try (var in = GameInstaller.class.getResourceAsStream("/launcher/branding/emblem-128.png")) {
			if (in == null) return null;
			return "data:image/png;base64," + Base64.getEncoder().encodeToString(in.readAllBytes());
		} catch (IOException e) { return null; }
	}

	/** True when the profile exists and points at an installed Fabric version. */
	public boolean isInstalled(String instance, String mc, String loader) {
		Path json = paths.minecraftDir.resolve("versions").resolve(fabricVersionId(loader, mc)).resolve(fabricVersionId(loader, mc) + ".json");
		Path mods = paths.instanceDir(instance).resolve("mods");
		if (!Files.exists(json) || !Files.isDirectory(mods)) return false;
		try (Stream<Path> s = Files.list(mods)) {
			return s.anyMatch(p -> p.getFileName().toString().startsWith("ZMF-Marvel-Runtime-"));
		} catch (IOException e) { return false; }
	}
}

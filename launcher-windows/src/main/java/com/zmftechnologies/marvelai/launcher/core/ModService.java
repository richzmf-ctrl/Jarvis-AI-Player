package com.zmftechnologies.marvelai.launcher.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Mod, shader pack and resource pack management for one instance (files are disabled, never silently deleted). */
public final class ModService {
	public static final String DISABLED = ".disabled";
	private final Path gameDir;

	public ModService(Path gameDir) { this.gameDir = gameDir; }

	public Path modsDir() { return gameDir.resolve("mods"); }
	public Path shaderDir() { return gameDir.resolve("shaderpacks"); }
	public Path resourcePackDir() { return gameDir.resolve("resourcepacks"); }

	public record ModInfo(Path file, String id, String name, String version, String minecraftDep, boolean enabled, boolean core) {
		public String compatibility(String mc) {
			if (minecraftDep == null || minecraftDep.isBlank() || minecraftDep.equals("*")) return "Any";
			return depMatches(minecraftDep, mc) ? "Compatible" : "Requires Minecraft " + minecraftDep;
		}
	}

	/** Minimal Fabric version-predicate check for the forms mods actually use (~x.y, >=x, x.y.z, lists, "*"). */
	public static boolean depMatches(String dep, String mc) {
		for (String alt : dep.split("\\|\\|")) {
			boolean all = true;
			for (String term : alt.trim().split("\\s+")) {
				if (term.isBlank() || term.equals("*")) continue;
				if (term.startsWith("~")) { String b = term.substring(1); all &= mc.equals(b) || mc.startsWith(b + "."); }
				else if (term.startsWith(">=")) all &= VersionService.compareDotted(mc, term.substring(2)) >= 0;
				else if (term.startsWith("<=")) all &= VersionService.compareDotted(mc, term.substring(2)) <= 0;
				else if (term.startsWith(">")) all &= VersionService.compareDotted(mc, term.substring(1)) > 0;
				else if (term.startsWith("<")) all &= VersionService.compareDotted(mc, term.substring(1)) < 0;
				else if (term.endsWith(".x")) all &= mc.startsWith(term.substring(0, term.length() - 1));
				else all &= mc.equals(term);
			}
			if (all) return true;
		}
		return false;
	}

	public List<ModInfo> mods() {
		List<ModInfo> out = new ArrayList<>();
		if (!Files.isDirectory(modsDir())) return out;
		try (Stream<Path> s = Files.list(modsDir())) {
			for (Path p : s.sorted().toList()) {
				String n = p.getFileName().toString();
				boolean enabled = n.endsWith(".jar");
				if (!enabled && !n.endsWith(".jar" + DISABLED)) continue;
				out.add(read(p, enabled));
			}
		} catch (IOException ignored) { }
		return out;
	}

	static ModInfo read(Path jar, boolean enabled) {
		String id = jar.getFileName().toString(), name = id, version = "?", mc = null;
		try (ZipFile z = new ZipFile(jar.toFile())) {
			ZipEntry e = z.getEntry("fabric.mod.json");
			if (e != null) try (InputStream in = z.getInputStream(e)) {
				JsonObject o = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
				id = o.has("id") ? o.get("id").getAsString() : id;
				name = o.has("name") ? o.get("name").getAsString() : id;
				version = o.has("version") ? o.get("version").getAsString() : version;
				if (o.has("depends") && o.getAsJsonObject("depends").has("minecraft")) {
					JsonElement d = o.getAsJsonObject("depends").get("minecraft");
					mc = d.isJsonArray() ? String.join(" || ", d.getAsJsonArray().asList().stream().map(JsonElement::getAsString).toList()) : d.getAsString();
				}
			}
		} catch (Exception ignored) { }
		boolean core = id.equals("zmf_marvel") || id.equals("fabric-api");
		return new ModInfo(jar, id, name, version, mc, enabled, core);
	}

	public void setEnabled(ModInfo m, boolean enabled) throws IOException {
		if (m.core() && !enabled) throw new IOException(m.name() + " is required by Minecraft: Marvel AI and cannot be disabled here.");
		String n = m.file().getFileName().toString();
		Path target = enabled ? m.file().resolveSibling(n.replace(".jar" + DISABLED, ".jar")) : m.file().resolveSibling(n + DISABLED);
		if (!target.equals(m.file())) Files.move(m.file(), target, StandardCopyOption.REPLACE_EXISTING);
	}

	public Path addFile(Path source, Path dir) throws IOException {
		Files.createDirectories(dir);
		Path dst = dir.resolve(source.getFileName());
		Files.copy(source, dst, StandardCopyOption.REPLACE_EXISTING);
		return dst;
	}

	public List<Path> list(Path dir, String... extensions) {
		if (!Files.isDirectory(dir)) return List.of();
		try (Stream<Path> s = Files.list(dir)) {
			return s.filter(p -> {
				String n = p.getFileName().toString().toLowerCase();
				if (Files.isDirectory(p)) return true;
				for (String e : extensions) if (n.endsWith(e)) return true;
				return false;
			}).sorted().toList();
		} catch (IOException e) { return List.of(); }
	}

	/** Shader packs need the Iris mod (not bundled). */
	public boolean shaderLoaderInstalled() {
		return mods().stream().anyMatch(m -> m.enabled() && (m.id().equals("iris") || m.id().equals("oculus")));
	}
}

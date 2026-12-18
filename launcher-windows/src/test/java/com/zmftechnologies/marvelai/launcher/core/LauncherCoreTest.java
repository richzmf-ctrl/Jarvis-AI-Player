package com.zmftechnologies.marvelai.launcher.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zmftechnologies.marvelai.engines.universe.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LauncherCoreTest {

	@Test
	void versionSupportRules() {
		assertEquals(VersionService.Support.SUPPORTED, VersionService.evaluate("26.4", "26.4"));
		assertEquals(VersionService.Support.UNTESTED_PATCH, VersionService.evaluate("26.4.1", "26.4"));
		assertEquals(VersionService.Support.UNSUPPORTED, VersionService.evaluate("26.3", "26.4"));
		assertEquals(VersionService.Support.UNSUPPORTED, VersionService.evaluate("26.40", "26.4"));
		assertEquals(VersionService.Support.UNSUPPORTED, VersionService.evaluate("27.1", "26.4"));
		assertEquals(VersionService.Support.UNSUPPORTED, VersionService.evaluate(null, "26.4"));
	}

	@Test
	void picksNewestFabricApiForVersion() {
		String xml = "<versions><version>0.168.0+26.4</version><version>0.169.4+26.4</version><version>0.169.10+26.4</version>"
				+ "<version>0.170.0+26.5</version><version>0.169.12+26.4.1</version></versions>";
		assertEquals("0.169.10+26.4", VersionService.newestFabricApi(xml, "26.4"));
		assertEquals("0.170.0+26.5", VersionService.newestFabricApi(xml, "26.5"));
		assertNull(VersionService.newestFabricApi(xml, "26.6"));
	}

	@Test
	void fabricDependencyPredicates() {
		assertTrue(ModService.depMatches("~26.4", "26.4"));
		assertTrue(ModService.depMatches("~26.4", "26.4.1"));
		assertFalse(ModService.depMatches("~26.4", "26.5"));
		assertTrue(ModService.depMatches(">=26.1 <27", "26.4"));
		assertFalse(ModService.depMatches(">=26.5", "26.4"));
		assertTrue(ModService.depMatches("1.21.4 || 26.4", "26.4"));
		assertTrue(ModService.depMatches("26.x", "26.4"));
		assertTrue(ModService.depMatches("*", "26.4"));
	}

	@Test
	void updateComparison() {
		assertTrue(UpdateService.isNewer("v0.1.2", "0.1.1"));
		assertTrue(UpdateService.isNewer("V0.2.0-beta", "0.1.1"));
		assertFalse(UpdateService.isNewer("v0.1.1", "0.1.1"));
		assertFalse(UpdateService.isNewer("v0.1.0", "0.1.1"));
	}

	@Test
	void performancePresetKeepsOtherOptions(@TempDir Path dir) throws Exception {
		Files.writeString(dir.resolve("options.txt"), "fov:0.5\nrenderDistance:24\nlang:\"en_us\"\n");
		Performance.applyVideoOptions(dir, Performance.Preset.POTATO);
		List<String> lines = Files.readAllLines(dir.resolve("options.txt"));
		assertTrue(lines.contains("fov:0.5"));
		assertTrue(lines.contains("lang:\"en_us\""));
		assertTrue(lines.contains("renderDistance:6"));
		assertTrue(lines.contains("simulationDistance:5"));
		assertTrue(lines.contains("particles:2"));
		assertEquals(1, lines.stream().filter(l -> l.startsWith("renderDistance:")).count());
		assertEquals(Performance.Preset.PERFORMANCE, Performance.recommend(16));
		assertTrue(Performance.Preset.PERFORMANCE.jvmArgs().contains("-Xmx3G"));
	}

	@Test
	void runtimeSettingsFollowPreset(@TempDir Path dir) throws Exception {
		UniverseFiles f = new UniverseFiles(dir);
		f.writeRuntimeSettings(Performance.Preset.HOLLYWOOD_ULTRA);
		RuntimeSettings s = f.runtimeSettings();
		assertEquals("HOLLYWOOD_ULTRA", s.performancePreset);
		assertEquals(12, s.maxPopulation);
		assertEquals(160, s.aiSimulationRadius);
	}

	@Test
	void skinPackIsCreatedEnabledAndValidated(@TempDir Path dir) throws Exception {
		Files.writeString(dir.resolve("options.txt"), "resourcePacks:[\"vanilla\",\"fabric\"]\n");
		UniverseFiles f = new UniverseFiles(dir);
		Path good = dir.resolve("good.png"), bad = dir.resolve("bad.png");
		ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB), "png", good.toFile());
		ImageIO.write(new BufferedImage(100, 50, BufferedImage.TYPE_INT_ARGB), "png", bad.toFile());
		f.importSkin("Tony_Stark", good);
		assertTrue(Files.exists(dir.resolve("resourcepacks/zmf-marvel-skins/assets/zmf_marvel/textures/entity/skins/tony_stark.png")));
		assertTrue(Files.exists(dir.resolve("resourcepacks/zmf-marvel-skins/pack.mcmeta")));
		assertThrows(Exception.class, () -> f.importSkin("Bad", bad));
		f.ensureSkinPack();   // idempotent
		String opts = Files.readString(dir.resolve("options.txt"));
		assertTrue(opts.contains("resourcePacks:[\"vanilla\",\"fabric\",\"file/zmf-marvel-skins\"]"), opts);
	}

	@Test
	void charactersAndRequestsRoundTrip(@TempDir Path dir) throws Exception {
		UniverseFiles f = new UniverseFiles(dir);
		CharacterProfile c = new CharacterProfile();
		c.name = "Aunt May"; c.username = "AuntMay"; c.inspiredByRealPerson = true;
		f.saveCharacter(c);
		assertEquals(1, f.characters().size());
		assertEquals("Aunt May (fictional AI simulation)", f.characters().get(0).displayLabel());
		CharacterProfile bad = new CharacterProfile();
		bad.username = "x";
		assertThrows(Exception.class, () -> f.saveCharacter(bad));
		PendingUniverse p = new PendingUniverse();
		p.name = "Test"; p.characters.add(c);
		f.writePendingUniverse(p);
		assertEquals("Test", f.pendingUniverse().orElseThrow().name);
		LauncherRequest r = new LauncherRequest();
		r.becomeGodEmperor = true;
		f.writeRequest(r);
		JsonObject o = JsonParser.parseString(Files.readString(dir.resolve("zmf-marvel/request.json"))).getAsJsonObject();
		assertTrue(o.get("becomeGodEmperor").getAsBoolean());
		f.writeQuickPlay("open", "My World");
		assertEquals("open", JsonParser.parseString(Files.readString(dir.resolve("zmf-marvel/quickplay.json"))).getAsJsonObject().get("action").getAsString());
	}

	@Test
	void worldsAreListedReadOnly(@TempDir Path dir) throws Exception {
		Path w = Files.createDirectories(dir.resolve("saves/World 1"));
		Files.writeString(w.resolve("level.dat"), "x");
		UniverseState u = new UniverseState();
		u.name = "Avengers Universe";
		new UniverseStore(w.resolve("zmf_marvel"), 3).save(u);
		Path primary = w.resolve("zmf_marvel/universe.json");
		long before = Files.getLastModifiedTime(primary).toMillis();
		String content = Files.readString(primary);
		var worlds = new UniverseFiles(dir).worlds();
		assertEquals(1, worlds.size());
		assertEquals("Avengers Universe", worlds.get(0).displayName());
		assertEquals(content, Files.readString(primary));
		assertEquals(before, Files.getLastModifiedTime(primary).toMillis());
		// a damaged primary is never quarantined or rewritten by the launcher
		Files.writeString(primary, "{ broken");
		new UniverseFiles(dir).worlds();
		assertEquals("{ broken", Files.readString(primary));
		try (var s = Files.list(w.resolve("zmf_marvel"))) { assertTrue(s.noneMatch(p -> p.getFileName().toString().contains("corrupt"))); }
	}

	@Test
	void installerWritesProfileAndKeepsOtherProfiles(@TempDir Path dir) throws Exception {
		Path mc = Files.createDirectories(dir.resolve(".minecraft"));
		Files.writeString(mc.resolve("launcher_profiles.json"), "{\"profiles\":{\"abc\":{\"name\":\"Vanilla\",\"type\":\"latest-release\"}},\"settings\":{\"crashAssistance\":true},\"version\":3}");
		AppPaths paths = new AppPaths(dir.resolve("app"), dir.resolve("data"), mc, false);
		new GameInstaller(paths, s -> {}).writeProfile("default", "fabric-loader-0.20.1-26.4", paths.instanceDir("default"), Performance.Preset.PERFORMANCE);
		JsonObject root = JsonParser.parseString(Files.readString(mc.resolve("launcher_profiles.json"))).getAsJsonObject();
		JsonObject profiles = root.getAsJsonObject("profiles");
		assertTrue(profiles.has("abc"), "existing profiles must be kept");
		JsonObject p = profiles.getAsJsonObject("zmf-marvel-ai-default");
		assertEquals("Minecraft: Marvel AI", p.get("name").getAsString());
		assertEquals("fabric-loader-0.20.1-26.4", p.get("lastVersionId").getAsString());
		assertTrue(p.get("javaArgs").getAsString().contains("-Xmx3G"));
		assertTrue(root.getAsJsonObject("settings").get("crashAssistance").getAsBoolean());
		assertTrue(Files.exists(mc.resolve("launcher_profiles.json.marvel-ai-backup")));
	}

	@Test
	void installRefusesWithoutOfficialLauncherFolder(@TempDir Path dir) {
		AppPaths paths = new AppPaths(dir.resolve("app"), dir.resolve("data"), dir.resolve("missing"), false);
		var ex = assertThrows(java.io.IOException.class, () -> new GameInstaller(paths, s -> {}).install("default", "26.4", "0.20.1", "0.169.4+26.4", Performance.Preset.POTATO));
		assertTrue(ex.getMessage().contains("official Minecraft Launcher"));
	}
}

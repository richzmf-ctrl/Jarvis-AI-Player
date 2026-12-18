package com.zmftechnologies.marvelai.launcher.core;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Where everything lives. Installed: data under %APPDATA%\ZMF Marvel AI. Portable: a file named
 * {@code portable.txt} next to the executable keeps all launcher data in {@code <app>\data} instead.
 * Minecraft itself (assets, libraries, the game) is never copied: the official Minecraft Launcher keeps its
 * shared files in %APPDATA%\.minecraft and downloads them itself after Microsoft sign-in.
 */
public final class AppPaths {
	public final Path appDir;          // install / portable folder (contains app\, mods\, runtime\)
	public final Path dataDir;         // launcher-owned data
	public final Path minecraftDir;    // official launcher's .minecraft
	public final boolean portable;

	public AppPaths(Path appDir, Path dataDir, Path minecraftDir, boolean portable) {
		this.appDir = appDir; this.dataDir = dataDir; this.minecraftDir = minecraftDir; this.portable = portable;
	}

	public static boolean isWindows() { return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"); }

	public static AppPaths detect() {
		Path app = locateAppDir();
		boolean portable = Files.exists(app.resolve("portable.txt"));
		Path data;
		if (portable) data = app.resolve("data");
		else if (isWindows() && System.getenv("APPDATA") != null) data = Path.of(System.getenv("APPDATA"), "ZMF Marvel AI");
		else data = Path.of(System.getProperty("user.home"), ".zmf-marvel-ai");
		return new AppPaths(app, data, officialMinecraftDir(), portable);
	}

	public static Path officialMinecraftDir() {
		if (isWindows() && System.getenv("APPDATA") != null) return Path.of(System.getenv("APPDATA"), ".minecraft");
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		Path home = Path.of(System.getProperty("user.home"));
		return os.contains("mac") ? home.resolve("Library/Application Support/minecraft") : home.resolve(".minecraft");
	}

	/** The folder above app\marvel-ai-launcher.jar, or the working directory when run from an IDE. */
	static Path locateAppDir() {
		try {
			Path jar = Path.of(AppPaths.class.getProtectionDomain().getCodeSource().getLocation().toURI());
			if (Files.isRegularFile(jar) && jar.getParent() != null && jar.getParent().getFileName().toString().equals("app"))
				return jar.getParent().getParent();
		} catch (URISyntaxException | SecurityException ignored) { }
		return Path.of("").toAbsolutePath();
	}

	/** Dedicated game directory for one Marvel AI instance (worlds, mods, configs stay separate from vanilla). */
	public Path instanceDir(String instance) { return dataDir.resolve("instances").resolve(instance); }
	public Path settingsFile() { return dataDir.resolve("launcher-settings.json"); }
	public Path logsDir() { return dataDir.resolve("logs"); }
	public Path bundledModsDir() { return appDir.resolve("mods"); }
	public Path brandingDir() { return appDir.resolve("branding"); }
	public Path docsDir() { return appDir.resolve("docs"); }
}

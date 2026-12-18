package com.zmftechnologies.marvelai.launcher.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Starts the game through the official Minecraft Launcher, which performs Microsoft sign-in and ownership
 * verification and downloads Minecraft from Mojang. This launcher never handles account credentials.
 */
public final class LaunchService {
	/** Microsoft Store / Xbox app package family of the official Minecraft Launcher. */
	static final String STORE_APP = "shell:AppsFolder\\Microsoft.4297127D64EC6_8wekyb3d8bbwe!Minecraft";

	private LaunchService() {}

	public static List<Path> candidateLaunchers() {
		List<Path> c = new ArrayList<>();
		String pf86 = System.getenv("ProgramFiles(x86)"), pf = System.getenv("ProgramFiles"), local = System.getenv("LOCALAPPDATA");
		if (pf86 != null) c.add(Path.of(pf86, "Minecraft Launcher", "MinecraftLauncher.exe"));
		if (pf != null) c.add(Path.of(pf, "Minecraft Launcher", "MinecraftLauncher.exe"));
		c.add(Path.of("C:\\XboxGames\\Minecraft Launcher\\Content\\Minecraft.exe"));
		if (local != null) c.add(Path.of(local, "Programs", "Minecraft Launcher", "MinecraftLauncher.exe"));
		return c;
	}

	public static Optional<Path> findOfficialLauncher() {
		return candidateLaunchers().stream().filter(Files::isRegularFile).findFirst();
	}

	/** Opens the official launcher (desktop install first, then the Microsoft Store app). */
	public static String openOfficialLauncher() throws IOException {
		if (!AppPaths.isWindows()) throw new IOException("The official Minecraft Launcher integration is Windows-only.");
		Optional<Path> exe = findOfficialLauncher();
		if (exe.isPresent()) {
			new ProcessBuilder(exe.get().toString()).directory(exe.get().getParent().toFile()).start();
			return "Opened " + exe.get();
		}
		new ProcessBuilder("explorer.exe", STORE_APP).start();
		return "Opened the Minecraft Launcher app from the Microsoft Store";
	}

	public static void openFolder(Path dir) throws IOException {
		Files.createDirectories(dir);
		if (AppPaths.isWindows()) new ProcessBuilder("explorer.exe", dir.toAbsolutePath().toString()).start();
		else if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().open(dir.toFile());
	}

	public static void openUrl(String url) throws IOException {
		if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
		else if (AppPaths.isWindows()) new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
	}
}

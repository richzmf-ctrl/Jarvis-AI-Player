package com.zmftechnologies.marvelai.launcher.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Launcher preferences (launcher-settings.json in the data folder). */
public final class LauncherSettings {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public String instance = "default";
	public String minecraftVersion = BuildInfo.MINECRAFT;
	public String preset = "";
	public int backupsToKeep = 5;
	public int logRetentionDays = 14;
	public boolean checkUpdatesOnStart = true;

	public static LauncherSettings load(Path f) {
		try { if (Files.exists(f)) return GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), LauncherSettings.class); }
		catch (Exception ignored) { }
		return new LauncherSettings();
	}

	public void save(Path f) throws IOException {
		Files.createDirectories(f.getParent());
		Files.writeString(f, GSON.toJson(this), StandardCharsets.UTF_8);
	}

	public Performance.Preset presetOrRecommended() {
		try { return Performance.Preset.valueOf(preset); }
		catch (Exception e) { return Performance.recommend(SystemInfo.totalRamBytes() / (1L << 30)); }
	}
}

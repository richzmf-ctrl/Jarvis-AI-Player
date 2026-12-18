package com.zmftechnologies.marvelai.launcher.core;

import java.io.InputStream;
import java.util.Properties;

/** Versions this launcher build was made and tested for (filled in by Gradle). */
public final class BuildInfo {
	public static final String VERSION, MINECRAFT, LOADER, FABRIC_API;
	static {
		Properties p = new Properties();
		try (InputStream in = BuildInfo.class.getResourceAsStream("/launcher/build.properties")) {
			if (in != null) p.load(in);
		} catch (Exception ignored) { }
		VERSION = p.getProperty("version", "0.1.1");
		MINECRAFT = p.getProperty("minecraft", "26.4");
		LOADER = p.getProperty("loader", "0.20.1");
		FABRIC_API = p.getProperty("fabricApi", "0.169.4+26.4");
	}
	public static final String PRODUCT = "Minecraft: Marvel AI";
	public static final String DEVELOPER = "ZMF Technologies";
	public static final String REPO = "richzmf-ctrl/jarvis-ai-player";
	private BuildInfo() {}
}

package com.zmftechnologies.marvelai.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zmftechnologies.marvelai.MarvelRuntime;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Launcher → game hand-off. The launcher's "Continue Universe" and "Create AI SMP" write
 * zmf-marvel/quickplay.json; when the title screen first appears the game opens that world (or the vanilla
 * Create World screen) directly. The file is consumed once. Only worlds inside this instance's saves folder are
 * opened, through Minecraft's own world-loading flow (including its backup/upgrade prompts).
 */
final class QuickPlayBridge {
	private static boolean done;

	private QuickPlayBridge() {}

	static void tick(Minecraft mc) {
		if (done || !(mc.gui.screen() instanceof TitleScreen)) return;
		done = true;
		Path f = FabricLoader.getInstance().getGameDir().resolve("zmf-marvel").resolve("quickplay.json");
		if (!Files.exists(f)) return;
		try {
			JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
			Files.delete(f);
			if (o.has("createdAt") && System.currentTimeMillis() - o.get("createdAt").getAsLong() > 10 * 60_000L) return; // stale
			String action = o.has("action") ? o.get("action").getAsString() : "";
			if ("create".equals(action)) {
				CreateWorldScreen.openFresh(mc, () -> mc.gui.setScreen(new TitleScreen()));
			} else if ("open".equals(action) && o.has("world")) {
				String world = o.get("world").getAsString();
				Path saves = FabricLoader.getInstance().getGameDir().resolve("saves");
				if (world.matches("[^/\\\\:]+") && Files.isDirectory(saves.resolve(world)))
					mc.createWorldOpenFlows().openWorld(world, () -> mc.gui.setScreen(new TitleScreen()));
			}
		} catch (Exception e) {
			MarvelRuntime.LOG.warn("Ignoring unreadable quickplay.json", e);
		}
	}
}

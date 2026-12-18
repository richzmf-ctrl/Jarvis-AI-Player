package com.zmftechnologies.marvelai.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.client.control.Autopilot;
import com.zmftechnologies.marvelai.client.gui.*;
import com.zmftechnologies.marvelai.client.render.AiPlayerRenderer;
import com.zmftechnologies.marvelai.client.render.RealitySkin;
import com.zmftechnologies.marvelai.net.StatePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.client.core.registries.BuiltInClientRegistries;

/** Client side of the ZMF Marvel Runtime: HUD, Power Wheel, Command Center, AI Controller, RealitySKIN. */
public final class MarvelClient implements ClientModInitializer {
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(MarvelRuntime.id("marvel_ai"));
	public static KeyMapping wheel, activate, center, controller, takeover, hud;

	@Override
	public void onInitializeClient() {
		EntityRenderers.register(BuiltInClientRegistries.ENTITY_RENDERER, MarvelRuntime.AI_PLAYER, AiPlayerRenderer::new);
		ClientPlayNetworking.registerGlobalReceiver(StatePayload.TYPE, (payload, ctx) -> ClientState.update(payload.json()));
		ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> { ClientState.connected = false; Autopilot.emergencyTakeover(); AiPlayerRenderer.clearCache(); });
		HudElementRegistry.addLast(MarvelRuntime.id("hud"), new MarvelHud());

		wheel = key("power_wheel", InputConstants.KEY_V);
		activate = key("activate_power", InputConstants.KEY_R);
		center = key("command_center", InputConstants.KEY_K);
		controller = key("ai_controller", InputConstants.KEY_J);
		takeover = key("manual_takeover", InputConstants.KEY_G);
		hud = key("toggle_hud", InputConstants.KEY_B);

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			QuickPlayBridge.tick(mc);
			while (takeover.consumeClick()) {
				if (Autopilot.mode().equals("MANUAL")) Autopilot.setMode("AUTONOMOUS"); else Autopilot.emergencyTakeover();
			}
			while (wheel.consumeClick()) if (mc.gui.screen() == null) mc.gui.setScreen(new PowerWheelScreen());
			while (activate.consumeClick()) {
				var w = ClientState.list("wheel");
				if (!w.isEmpty()) Cmd.run("marvel power use " + w.get(Math.min(MarvelHud.selectedSlot, w.size() - 1)));
			}
			while (center.consumeClick()) mc.gui.setScreen(new CommandCenterScreen());
			while (controller.consumeClick()) mc.gui.setScreen(new AskScreen());
			while (hud.consumeClick()) MarvelHud.visible = !MarvelHud.visible;
			Autopilot.tick(mc);
			RealitySkin.tick(mc);
		});
		MarvelRuntime.LOG.info("ZMF Marvel Runtime client ready (V Power Wheel, R activate, K Command Center, J AI Controller, G takeover)");
	}

	private static KeyMapping key(String name, int code) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zmf_marvel." + name, InputConstants.Type.KEYBOARD, code, CATEGORY));
	}
}

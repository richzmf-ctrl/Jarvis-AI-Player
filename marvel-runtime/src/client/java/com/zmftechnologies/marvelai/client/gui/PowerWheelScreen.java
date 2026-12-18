package com.zmftechnologies.marvelai.client.gui;

import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.client.ClientState;
import com.zmftechnologies.marvelai.engines.data.PowerDef;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Radial power selection wheel. Move the mouse toward a slice and click (or release the wheel key) to fire. */
public final class PowerWheelScreen extends Screen {
	private int hovered = -1;

	public PowerWheelScreen() { super(Component.literal("Power Wheel")); }

	@Override public boolean isPauseScreen() { return false; }

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		super.extractRenderState(g);
		List<String> wheel = ClientState.list("wheel");
		int cx = width / 2, cy = height / 2, r = 70;
		g.centeredText(font, "POWER WHEEL", cx, cy - r - 30, 0xFFF2C14E);
		if (wheel.isEmpty()) { g.centeredText(font, "Unlock active powers in the Power Command Center (K)", cx, cy, 0xFFFFFFFF); return; }
		int mx = (int) minecraft.mouseHandler.getScaledXPos(minecraft.getWindow()), my = (int) minecraft.mouseHandler.getScaledYPos(minecraft.getWindow());
		double ang = Math.atan2(my - cy, mx - cx);
		double dist = Math.hypot(mx - cx, my - cy);
		int n = wheel.size();
		hovered = dist < 18 ? -1 : (int) Math.floorMod(Math.round((ang + Math.PI / 2) / (2 * Math.PI / n)), n);
		for (int i = 0; i < n; i++) {
			double a = -Math.PI / 2 + i * 2 * Math.PI / n;
			int x = cx + (int) (Math.cos(a) * r), y = cy + (int) (Math.sin(a) * r);
			String id = wheel.get(i);
			PowerDef d = MarvelRuntime.presets().power(id).orElse(null);
			long cd = ClientState.cooldown(id);
			boolean sel = i == hovered;
			g.fill(x - 38, y - 11, x + 38, y + 11, sel ? 0xE0F2C14E : 0xC0101418);
			g.fill(x - 38, y + 10, x + 38, y + 11, 0xFF39FF6A);
			g.centeredText(font, d == null ? id : d.name(), x, y - 7, sel ? 0xFF000000 : 0xFFFFFFFF);
			g.centeredText(font, cd > 0 ? String.format("%.1fs", cd / 20.0) : (i + 1) + "", x, y + 2, cd > 0 ? 0xFFFF5555 : sel ? 0xFF202020 : 0xFFAAAAAA);
		}
		g.fill(cx - 3, cy - 3, cx + 3, cy + 3, 0xFF39FF6A);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
		fire();
		return true;
	}

	public void fire() {
		List<String> wheel = ClientState.list("wheel");
		if (hovered >= 0 && hovered < wheel.size()) {
			MarvelHud.selectedSlot = hovered;
			Cmd.run("marvel power use " + wheel.get(hovered));
		}
		onClose();
	}
}

package com.zmftechnologies.marvelai.client.gui;

import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.client.ClientState;
import com.zmftechnologies.marvelai.client.render.RealitySkin;
import com.zmftechnologies.marvelai.engines.data.HeroPreset;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;
import java.util.Locale;

/** ModuleDNA HUD: hero, suit, Power Cores, energy bar, Power Wheel slots with cooldowns and control mode. */
public final class MarvelHud implements HudElement {
	public static boolean visible = true;
	public static int selectedSlot = 0;

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		Minecraft mc = Minecraft.getInstance();
		if (!visible || !ClientState.connected || mc.player == null) return;
		String hero = ClientState.str("hero");
		HeroPreset h = MarvelRuntime.presets().hero(hero).orElse(null);
		int accent = h == null ? 0xFF39FF6A : 0xFF000000 | h.energyColorRgb();
		int x = 6, y = 6;
		g.fill(x - 3, y - 3, x + 150, y + 47, 0xB0101418);
		g.fill(x - 3, y - 3, x + 150, y - 2, 0xFFF2C14E);
		g.text(mc.font, h == null ? "MARVEL AI" : h.name().toUpperCase(Locale.ROOT), x, y, accent, true);
		String suit = h == null ? "" : RealitySkin.suitName(hero, mc.player);
		if (!suit.isEmpty()) g.text(mc.font, suit, x, y + 10, 0xFFB0B0B0, false);
		g.text(mc.font, String.format(Locale.ROOT, "Power Cores: %.2f", ClientState.num("cores")), x, y + 20, 0xFFFFE07A, true);
		double e = ClientState.num("energy"), max = Math.max(1, ClientState.num("maxEnergy"));
		g.fill(x, y + 31, x + 140, y + 36, 0xFF202020);
		g.fill(x, y + 31, x + (int) (140 * e / max), y + 36, accent);
		String control = ClientState.str("control");
		g.text(mc.font, ClientState.str("mode") + (control.equals("MANUAL") ? "" : " | AI: " + control), x, y + 38, control.equals("MANUAL") ? 0xFF808080 : 0xFF39FF6A, false);
		// Power Wheel quick slots (keys 1-8 while holding the wheel; R activates the selected one)
		List<String> wheel = ClientState.list("wheel");
		int sx = mc.getWindow().getGuiScaledWidth() / 2 - wheel.size() * 11, sy = mc.getWindow().getGuiScaledHeight() - 62;
		for (int i = 0; i < wheel.size(); i++) {
			String id = wheel.get(i);
			int bx = sx + i * 22;
			long cd = ClientState.cooldown(id);
			g.fill(bx, sy, bx + 20, sy + 12, i == selectedSlot ? accent : 0xA0000000);
			g.centeredText(mc.font, abbreviate(id), bx + 10, sy + 2, cd > 0 ? 0xFF777777 : 0xFFFFFFFF);
			if (cd > 0) g.fill(bx, sy + 11, bx + (int) Math.min(20, cd / 5), sy + 12, 0xFFFF5555);
		}
	}

	static String abbreviate(String id) {
		String[] p = id.split("_");
		return p.length == 1 ? id.substring(0, Math.min(3, id.length())).toUpperCase(Locale.ROOT)
				: (p[0].substring(0, 1) + p[1].substring(0, Math.min(2, p[1].length()))).toUpperCase(Locale.ROOT);
	}
}

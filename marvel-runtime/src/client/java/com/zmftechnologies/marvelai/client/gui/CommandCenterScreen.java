package com.zmftechnologies.marvelai.client.gui;

import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.client.ClientState;
import com.zmftechnologies.marvelai.engines.data.HeroPreset;
import com.zmftechnologies.marvelai.engines.data.PowerDef;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

/**
 * ModuleDNA — Power Command Center. Tabs: Powers (by category, searchable), Effects, Heroes, Cores
 * (Sacrifice Chamber + XP Reactor + ascension modes), AI (inhabitants and orders).
 */
public final class CommandCenterScreen extends Screen {
	private static final List<String> TABS = List.of("Powers", "Effects", "Heroes", "Cores", "AI");
	private static String tab = "Powers";
	private static String category = "physical";
	private EditBox search;

	public CommandCenterScreen() { super(Component.literal("Power Command Center")); }

	@Override public boolean isPauseScreen() { return false; }

	@Override
	protected void init() {
		int x = 10;
		for (String t : TABS) {
			addRenderableWidget(Button.builder(Component.literal(t.equals(tab) ? "> " + t + " <" : t), b -> { tab = t; rebuild(); }).bounds(x, 26, 70, 18).build());
			x += 74;
		}
		addRenderableWidget(Button.builder(Component.literal("BECOME GOD EMPEROR DOOM"), b -> minecraft.gui.setScreen(new ConfirmDoomScreen(this)))
				.bounds(width - 170, 26, 160, 18).build());
		int top = 52;
		switch (tab) {
			case "Powers" -> powers(top);
			case "Effects" -> effects(top);
			case "Heroes" -> heroes(top);
			case "Cores" -> cores(top);
			case "AI" -> ai(top);
		}
	}

	private void rebuild() { clearWidgets(); init(); }

	private void powers(int top) {
		int x = 10;
		for (String c : List.of("physical", "movement", "energy", "elemental", "mystic", "special")) {
			addRenderableWidget(Button.builder(Component.literal(c.equals(category) ? "[" + c + "]" : c), b -> { category = c; rebuild(); }).bounds(x, top, 66, 16).build());
			x += 68;
		}
		String q = search == null ? "" : search.getValue();
		search = new EditBox(font, x + 6, top, 120, 16, Component.literal("Search"));
		search.setValue(q);
		search.setResponder(s -> rebuild());
		addRenderableWidget(search);
		Set<String> unlocked = new HashSet<>(ClientState.list("unlocked")), disabled = new HashSet<>(ClientState.list("disabled"));
		int y = top + 22;
		for (PowerDef d : MarvelRuntime.presets().powers().values()) {
			if (q.isBlank() ? !d.category().equals(category) : !d.name().toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))) continue;
			boolean has = unlocked.contains(d.id());
			String label = String.format(Locale.ROOT, "%03d %s — %s", d.number(), d.name(), has ? (disabled.contains(d.id()) ? "DISABLED" : "UNLOCKED") : d.cost() + " cores");
			addRenderableWidget(Button.builder(Component.literal(label), b -> {}).bounds(10, y, 250, 18).build()).active = false;
			if (!has) addRenderableWidget(Button.builder(Component.literal("Unlock"), b -> Cmd.run("marvel power unlock " + d.id())).bounds(264, y, 60, 18).build());
			else {
				addRenderableWidget(Button.builder(Component.literal(disabled.contains(d.id()) ? "Enable" : "Disable"), b -> Cmd.run("marvel power " + (disabled.contains(d.id()) ? "enable " : "disable ") + d.id())).bounds(264, y, 60, 18).build());
				if (d.isActive() || d.isToggle()) addRenderableWidget(Button.builder(Component.literal("Use"), b -> Cmd.run("marvel power use " + d.id())).bounds(328, y, 40, 18).build());
				for (int lvl = 1; lvl <= 3; lvl++) { int L = lvl; addRenderableWidget(Button.builder(Component.literal("L" + lvl), b -> Cmd.run("marvel power level " + d.id() + " " + L)).bounds(372 + (lvl - 1) * 26, y, 24, 18).build()); }
				if (d.isActive()) for (int s = 1; s <= 8; s++) { int S = s; addRenderableWidget(Button.builder(Component.literal("" + s), b -> Cmd.run("marvel power wheel " + S + " " + d.id())).bounds(452 + (s - 1) * 18, y, 16, 18).build()); }
			}
			y += 21;
			if (y > height - 30) break;
		}
	}

	private void effects(int top) {
		int y = top;
		for (String id : MarvelRuntime.presets().effects()) {
			addRenderableWidget(Button.builder(Component.literal(id.replace('_', ' ')), b -> {}).bounds(10, y, 130, 18).build()).active = false;
			for (int lvl = 1; lvl <= MarvelRuntime.presets().effectMaxLevel(id); lvl++) {
				int L = lvl;
				addRenderableWidget(Button.builder(Component.literal("Unlock " + lvl), b -> Cmd.run("marvel effect unlock " + id + " " + L)).bounds(144 + (lvl - 1) * 62, y, 60, 18).build());
			}
			addRenderableWidget(Button.builder(Component.literal("Toggle"), b -> Cmd.run("marvel effect toggle " + id)).bounds(400, y, 60, 18).build());
			y += 20;
		}
	}

	private void heroes(int top) {
		int i = 0;
		for (HeroPreset h : MarvelRuntime.presets().heroes().values()) {
			int col = i % 3, row = i / 3;
			addRenderableWidget(Button.builder(Component.literal(String.format("%03d %s", h.number(), h.name())), b -> Cmd.run("marvel hero " + h.id()))
					.bounds(10 + col * 170, top + row * 24, 164, 20).build());
			i++;
		}
	}

	private void cores(int top) {
		String[][] actions = {
				{"Sacrifice held stack", "marvel sacrifice hand"}, {"Sacrifice ALL eligible items", "marvel sacrifice all"},
				{"Sacrifice values", "marvel sacrifice table"}, {"Convert all XP", "marvel xp convert 0 100"},
				{"Convert XP, keep 100", "marvel xp convert 100 100"}, {"Auto XP: ON (keep 50)", "marvel xp auto true 50 100"},
				{"Auto XP: OFF", "marvel xp auto false"}, {"Conversion history", "marvel xp history"},
				{"Mode: Survival x1", "marvel mode survival"}, {"Mode: Enhanced x5", "marvel mode enhanced"},
				{"Mode: Cosmic x25", "marvel mode cosmic"}, {"Mode: Ascension x100", "marvel mode ascension"},
				{"God Emperor Mode ON", "marvel godmode true"}, {"God Emperor Mode OFF", "marvel godmode false"},
				{"Destructive powers ON", "marvel rule destructivePowers true"}, {"Destructive powers OFF", "marvel rule destructivePowers false"},
				{"Cinematics ON", "marvel rule cinematics true"}, {"Cinematics OFF (skip)", "marvel rule cinematics false"},
		};
		for (int i = 0; i < actions.length; i++) {
			String[] a = actions[i];
			addRenderableWidget(Button.builder(Component.literal(a[0]), b -> Cmd.run(a[1])).bounds(10 + (i % 3) * 190, top + (i / 3) * 24, 184, 20).build());
		}
	}

	private void ai(int top) {
		int y = top;
		for (var el : ClientState.ai()) {
			var o = el.getAsJsonObject();
			String name = o.get("name").getAsString();
			addRenderableWidget(Button.builder(Component.literal(name + " — " + o.get("objective").getAsString()), b -> Cmd.run("marvel ai info " + name)).bounds(10, y, 230, 18).build());
			addRenderableWidget(Button.builder(Component.literal("Follow"), b -> Cmd.run("marvel ai order " + name + " follow me")).bounds(244, y, 50, 18).build());
			addRenderableWidget(Button.builder(Component.literal("Protect"), b -> Cmd.run("marvel ai order " + name + " protect me")).bounds(296, y, 54, 18).build());
			addRenderableWidget(Button.builder(Component.literal("Free"), b -> Cmd.run("marvel ai order " + name + " stop")).bounds(352, y, 40, 18).build());
			addRenderableWidget(Button.builder(Component.literal("Observe"), b -> { Cmd.run("marvel observe " + name); onClose(); }).bounds(394, y, 54, 18).build());
			addRenderableWidget(Button.builder(Component.literal("Collect"), b -> Cmd.run("marvel collect " + name)).bounds(450, y, 54, 18).build());
			y += 20;
		}
		addRenderableWidget(Button.builder(Component.literal("+ Add AI player"), b -> Cmd.run("marvel ai add")).bounds(10, y + 6, 120, 18).build());
		addRenderableWidget(Button.builder(Component.literal("Universe History"), b -> Cmd.run("marvel history 15")).bounds(134, y + 6, 120, 18).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		g.fill(0, 0, width, height, 0xE00A0C0F);
		g.fill(0, 20, width, 21, 0xFFF2C14E);
		g.text(font, "MINECRAFT: MARVEL AI — POWER COMMAND CENTER", 10, 7, 0xFFF2C14E, true);
		g.text(font, String.format(Locale.ROOT, "Cores %.2f   Energy %d   XP %d   %s", ClientState.num("cores"), (int) ClientState.num("energy"), (long) ClientState.num("xp"), ClientState.str("mode")),
				width - 300, 7, 0xFF39FF6A, false);
		super.extractRenderState(g);
	}

	/** Confirmation before modifying existing progression settings. */
	static final class ConfirmDoomScreen extends Screen {
		private final Screen parent;
		ConfirmDoomScreen(Screen parent) { super(Component.literal("Confirm")); this.parent = parent; }
		@Override protected void init() {
			addRenderableWidget(Button.builder(Component.literal("Ascend + God Emperor Mode (unlock all)"), b -> { Cmd.run("marvel godmode true"); minecraft.gui.setScreen(null); })
					.bounds(width / 2 - 140, height / 2, 280, 20).build());
			addRenderableWidget(Button.builder(Component.literal("Doom identity only (keep progression)"), b -> { Cmd.run("marvel doom"); minecraft.gui.setScreen(null); })
					.bounds(width / 2 - 140, height / 2 + 24, 280, 20).build());
			addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> minecraft.gui.setScreen(parent)).bounds(width / 2 - 140, height / 2 + 48, 280, 20).build());
		}
		@Override public void extractRenderState(GuiGraphicsExtractor g) {
			g.fill(0, 0, width, height, 0xF0050505);
			g.centeredText(font, "BECOME GOD EMPEROR DOOM", width / 2, height / 2 - 40, 0xFFE6E6E6);
			g.centeredText(font, "God Emperor Mode changes this universe's rules (energy, cooldowns, invulnerability, flight).", width / 2, height / 2 - 24, 0xFFAAAAAA);
			super.extractRenderState(g);
		}
	}
}

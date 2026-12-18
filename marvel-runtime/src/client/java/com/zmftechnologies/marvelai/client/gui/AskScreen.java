package com.zmftechnologies.marvelai.client.gui;

import com.zmftechnologies.marvelai.client.control.Autopilot;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** ZMF LivingPlayer AI V4 — AI Controller: control modes and natural-language instructions. */
public final class AskScreen extends Screen {
	private EditBox box;

	public AskScreen() { super(Component.literal("AI Controller")); }

	@Override public boolean isPauseScreen() { return false; }

	@Override
	protected void init() {
		box = new EditBox(font, width / 2 - 160, height / 2 - 10, 320, 20, Component.literal("Instruction"));
		box.setMaxLength(200);
		addRenderableWidget(box);
		setInitialFocus(box);
		String[] modes = {"MANUAL", "ASSISTANT", "SHARED", "AUTONOMOUS", "OBSERVER", "ASCENSION"};
		for (int i = 0; i < modes.length; i++) {
			String m = modes[i];
			addRenderableWidget(Button.builder(Component.literal(m.charAt(0) + m.substring(1).toLowerCase()), b -> { Autopilot.setMode(m); onClose(); })
					.bounds(width / 2 - 160 + (i % 3) * 108, height / 2 + 20 + (i / 3) * 22, 104, 20).build());
		}
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (e.key() == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN && !box.getValue().isBlank()) {
			Autopilot.instruct(box.getValue());
			onClose();
			return true;
		}
		return super.keyPressed(e);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		g.fill(0, 0, width, height, 0xC0050505);
		g.centeredText(font, "AI CONTROLLER — tell the AI what to do (Enter)", width / 2, height / 2 - 40, 0xFFF2C14E);
		g.centeredText(font, "e.g. \"Become God Emperor Doom\", \"Build Castle Doom\", \"Protect my family\", \"Continue playing while I watch\"", width / 2, height / 2 - 26, 0xFFAAAAAA);
		g.centeredText(font, "Current mode: " + Autopilot.mode() + "   |   Press G or any movement key for instant manual takeover", width / 2, height / 2 + 70, 0xFF39FF6A);
		super.extractRenderState(g);
	}
}

package com.zmftechnologies.marvelai.client.gui;

import net.minecraft.client.Minecraft;

/** Every UI action is a validated server command; the client never changes gameplay state directly. */
public final class Cmd {
	private Cmd() {}
	public static void run(String command) {
		var p = Minecraft.getInstance().player;
		if (p != null) p.connection.sendCommand(command.startsWith("/") ? command.substring(1) : command);
	}
}

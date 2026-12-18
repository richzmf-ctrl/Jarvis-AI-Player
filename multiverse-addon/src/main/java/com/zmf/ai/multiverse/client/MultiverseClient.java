package com.zmf.ai.multiverse.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.zmf.ai.multiverse.clone.CloneCapture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Client side of the Multiverse addon: the Multiverse screen (key U) and the capture engine. */
public final class MultiverseClient implements ClientModInitializer {
    private static KeyMapping key;
    public static com.zmf.ai.multiverse.dev.MultiverseAutoTest test;
    public static volatile String pendingOpen;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("zmf_multiverse", "multiverse"));
        key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zmf_multiverse.screen", InputConstants.KEY_U, cat));
        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> CloneCapture.get().capture(chunk));
        ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> { if (CloneCapture.get().active()) CloneCapture.get().stop(); });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            CloneCapture.get().tick(mc);
            while (key.consumeClick()) if (mc.gui.screen() == null) mc.gui.setScreen(new MultiverseScreen(null));
            if (pendingOpen != null && mc.level == null && mc.getSingleplayerServer() == null) {
                String id = pendingOpen; pendingOpen = null;
                mc.createWorldOpenFlows().openWorld(id, () -> mc.gui.setScreen(new net.minecraft.client.gui.screens.TitleScreen()));
            }
            if (test != null) test.tick();
        });
        ClientCommandRegistrationCallback.EVENT.register((d, ctx) -> d.register(ClientCommands.literal("zmfclone")
                .then(ClientCommands.literal("start").then(ClientCommands.argument("name", StringArgumentType.word())
                        .executes(c -> { c.getSource().sendError(Component.literal("Add '" + CloneCapture.CONFIRM + "' to confirm you own this server or have its owner's permission to copy it.")); return 0; })
                        .then(ClientCommands.argument("confirm", StringArgumentType.word()).executes(c -> {
                            String err = CloneCapture.get().start(Minecraft.getInstance(), StringArgumentType.getString(c, "name"), StringArgumentType.getString(c, "confirm"));
                            if (err != null) { c.getSource().sendError(Component.literal(err)); return 0; }
                            c.getSource().sendFeedback(Component.literal("Capturing the chunks you receive into universe clone '" + CloneCapture.get().name() + "'. Only areas you visit are copied; nothing is sent to the server."));
                            return 1;
                        }))))
                .then(ClientCommands.literal("stop").executes(c -> {
                    String r = CloneCapture.get().stop();
                    c.getSource().sendFeedback(Component.literal(r));
                    return 1;
                }))));
        if (Boolean.getBoolean("zmf.mv.autotest")) test = new com.zmf.ai.multiverse.dev.MultiverseAutoTest(Minecraft.getInstance());
    }
}

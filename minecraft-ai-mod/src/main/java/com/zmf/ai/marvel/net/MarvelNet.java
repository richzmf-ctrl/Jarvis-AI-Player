package com.zmf.ai.marvel.net;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Two JSON channels between the client UI and the integrated server. They only exist when the
 * server also runs the Marvel runtime (your own singleplayer universe): on any other server the
 * client cannot send them, so powers, AI SMP inhabitants, XP conversion and God Emperor Mode stay
 * out of unrelated multiplayer servers.
 */
public final class MarvelNet {
    public static final int MAX = 1 << 20;

    public record Act(String json) implements CustomPacketPayload {
        public static final Type<Act> TYPE = new Type<>(Identifier.fromNamespaceAndPath("zmf_marvel", "act"));
        public static final StreamCodec<io.netty.buffer.ByteBuf, Act> CODEC = ByteBufCodecs.stringUtf8(MAX).map(Act::new, Act::json);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Sync(String json) implements CustomPacketPayload {
        public static final Type<Sync> TYPE = new Type<>(Identifier.fromNamespaceAndPath("zmf_marvel", "sync"));
        public static final StreamCodec<io.netty.buffer.ByteBuf, Sync> CODEC = ByteBufCodecs.stringUtf8(MAX).map(Sync::new, Sync::json);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static boolean registered;

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        PayloadTypeRegistry.serverboundPlay().registerLarge(Act.TYPE, Act.CODEC, MAX + 16);
        PayloadTypeRegistry.clientboundPlay().registerLarge(Sync.TYPE, Sync.CODEC, MAX + 16);
    }
}

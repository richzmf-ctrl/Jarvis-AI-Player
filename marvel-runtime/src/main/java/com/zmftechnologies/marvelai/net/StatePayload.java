package com.zmftechnologies.marvelai.net;

import com.zmftechnologies.marvelai.MarvelRuntime;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server -> client snapshot of the player's Marvel state (cores, energy, powers, hero, AI roster). JSON body. */
public record StatePayload(String json) implements CustomPacketPayload {
	public static final Type<StatePayload> TYPE = new Type<>(MarvelRuntime.id("state"));
	public static final StreamCodec<RegistryFriendlyByteBuf, StatePayload> CODEC =
			ByteBufCodecs.stringUtf8(262_144).map(StatePayload::new, StatePayload::json).cast();

	@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}

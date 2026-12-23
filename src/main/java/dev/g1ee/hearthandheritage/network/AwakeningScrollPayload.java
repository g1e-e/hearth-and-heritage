package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client to server: the player scrolled while holding a channelled binding. */
public record AwakeningScrollPayload(boolean up) implements CustomPacketPayload {
	public static final Type<AwakeningScrollPayload> TYPE = new Type<>(HearthAndHeritage.id("awakening_scroll"));
	public static final StreamCodec<RegistryFriendlyByteBuf, AwakeningScrollPayload> CODEC =
			ByteBufCodecs.BOOL.map(AwakeningScrollPayload::new, AwakeningScrollPayload::up).cast();

	@Override
	public Type<AwakeningScrollPayload> type() {
		return TYPE;
	}
}

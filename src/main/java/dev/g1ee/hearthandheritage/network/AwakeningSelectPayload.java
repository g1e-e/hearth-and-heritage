package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client to server: the player scrolled to another awakening hotbar slot. */
public record AwakeningSelectPayload(int slot) implements CustomPacketPayload {
	public static final Type<AwakeningSelectPayload> TYPE = new Type<>(HearthAndHeritage.id("awakening_select"));
	public static final StreamCodec<RegistryFriendlyByteBuf, AwakeningSelectPayload> CODEC =
			ByteBufCodecs.VAR_INT.map(AwakeningSelectPayload::new, AwakeningSelectPayload::slot).cast();

	@Override
	public Type<AwakeningSelectPayload> type() {
		return TYPE;
	}
}

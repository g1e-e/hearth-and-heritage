package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.Optional;
import java.util.UUID;

/**
 * Server to client: the box in which a player holds time still.
 *
 * @param box      empty when time goes on
 * @param distance once the box stays put, how far away its owner has the destination; 0 while it still grows
 * @param aiming   whether the owner has the World Heart selected, so that the destination shows
 */
public record FreezeBoxPayload(UUID owner, Optional<FreezeBox> box, double distance, boolean aiming) implements CustomPacketPayload {
	public static final Type<FreezeBoxPayload> TYPE = new Type<>(HearthAndHeritage.id("freeze_box"));
	public static final StreamCodec<RegistryFriendlyByteBuf, FreezeBoxPayload> CODEC = StreamCodec.composite(
			UUIDUtil.STREAM_CODEC, FreezeBoxPayload::owner,
			FreezeBox.CODEC.apply(ByteBufCodecs::optional), FreezeBoxPayload::box,
			ByteBufCodecs.DOUBLE, FreezeBoxPayload::distance,
			ByteBufCodecs.BOOL, FreezeBoxPayload::aiming,
			FreezeBoxPayload::new
	);

	@Override
	public Type<FreezeBoxPayload> type() {
		return TYPE;
	}
}

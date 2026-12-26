package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.Optional;

/**
 * Server to client: the receiving player's own heritage. Only ever sent to the player it describes.
 *
 * @param heritage the player's heritage (Operator for operators), empty when they have none
 * @param chosen   for operators, the heritage picked in the heritage panel
 */
public record HeritageSyncPayload(Optional<Identifier> heritage, Optional<Identifier> chosen) implements CustomPacketPayload {
	public static final Type<HeritageSyncPayload> TYPE = new Type<>(HearthAndHeritage.id("heritage_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, HeritageSyncPayload> CODEC = StreamCodec.composite(
			Identifier.STREAM_CODEC.apply(ByteBufCodecs::optional), HeritageSyncPayload::heritage,
			Identifier.STREAM_CODEC.apply(ByteBufCodecs::optional), HeritageSyncPayload::chosen,
			HeritageSyncPayload::new
	);

	@Override
	public Type<HeritageSyncPayload> type() {
		return TYPE;
	}
}

package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.Optional;

/**
 * Server to client: the receiving player's own heritage, empty when they have none. Only ever sent to
 * the player it describes.
 */
public record HeritageSyncPayload(Optional<Identifier> heritage) implements CustomPacketPayload {
	public static final Type<HeritageSyncPayload> TYPE = new Type<>(HearthAndHeritage.id("heritage_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, HeritageSyncPayload> CODEC =
			Identifier.STREAM_CODEC.apply(ByteBufCodecs::optional).map(HeritageSyncPayload::new, HeritageSyncPayload::heritage).cast();

	@Override
	public Type<HeritageSyncPayload> type() {
		return TYPE;
	}
}

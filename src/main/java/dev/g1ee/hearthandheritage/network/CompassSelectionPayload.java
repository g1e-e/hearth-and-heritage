package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.Optional;

/**
 * Server to client: what the receiving player's recovery compass has selected, for the client-side
 * highlight only. Sent only to the player it describes.
 *
 * @param block    selected block (dimension + position), if a block is selected
 * @param entityId network id of the selected entity in the player's current level, or -1
 */
public record CompassSelectionPayload(Optional<GlobalPos> block, int entityId) implements CustomPacketPayload {
	public static final Type<CompassSelectionPayload> TYPE = new Type<>(HearthAndHeritage.id("compass_selection"));
	public static final StreamCodec<RegistryFriendlyByteBuf, CompassSelectionPayload> CODEC = StreamCodec.composite(
			GlobalPos.STREAM_CODEC.apply(ByteBufCodecs::optional), CompassSelectionPayload::block,
			ByteBufCodecs.VAR_INT, CompassSelectionPayload::entityId,
			CompassSelectionPayload::new
	);

	@Override
	public Type<CompassSelectionPayload> type() {
		return TYPE;
	}
}

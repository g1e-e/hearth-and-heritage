package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.List;

/**
 * Server to client: blocks that were taken out of a Create contraption or train carriage. Create has no packet for
 * this, because its contraptions never lose blocks while they move.
 *
 * @param entity the contraption's entity id
 * @param blocks positions within the contraption
 */
public record ContraptionBlocksTakenPayload(int entity, List<BlockPos> blocks) implements CustomPacketPayload {
	public static final Type<ContraptionBlocksTakenPayload> TYPE = new Type<>(HearthAndHeritage.id("contraption_blocks_taken"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ContraptionBlocksTakenPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, ContraptionBlocksTakenPayload::entity,
			BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), ContraptionBlocksTakenPayload::blocks,
			ContraptionBlocksTakenPayload::new);

	@Override
	public Type<ContraptionBlocksTakenPayload> type() {
		return TYPE;
	}
}

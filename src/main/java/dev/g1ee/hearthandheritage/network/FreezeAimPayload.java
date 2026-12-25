package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client to server, while choosing where a frozen box goes: a turn of the scroll wheel, or, right before
 * the click that swaps, where the player saw the destination.
 *
 * @param scroll notches away from the player, 0 for none
 * @param offset from the box to the destination
 */
public record FreezeAimPayload(int scroll, BlockPos offset) implements CustomPacketPayload {
	public static final Type<FreezeAimPayload> TYPE = new Type<>(HearthAndHeritage.id("freeze_aim"));
	public static final StreamCodec<ByteBuf, FreezeAimPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, FreezeAimPayload::scroll,
			BlockPos.STREAM_CODEC, FreezeAimPayload::offset,
			FreezeAimPayload::new
	);

	@Override
	public Type<FreezeAimPayload> type() {
		return TYPE;
	}
}

package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

/**
 * Server to client: two places are trading what they hold, and it is about to be seen flying over. Sent before
 * the client hears about any changed block, and followed by a {@link SwappedPayload} once it has all of them.
 *
 * @param from    names the box that was swapped, until time goes on in it
 * @param to      the same for where it went
 * @param maker   who swapped them
 * @param box     what was swapped, before it moved
 * @param offset  how far away it went
 * @param movable the bits of {@link dev.g1ee.hearthandheritage.timefreeze.BoxSwap#movable}
 * @param ticks   how long the flight takes
 */
public record FlightPayload(UUID from, UUID to, UUID maker, FreezeBox box, BlockPos offset, byte[] movable, int ticks) implements CustomPacketPayload {
	public static final Type<FlightPayload> TYPE = new Type<>(HearthAndHeritage.id("flight"));
	public static final StreamCodec<FriendlyByteBuf, FlightPayload> CODEC = StreamCodec.composite(
			UUIDUtil.STREAM_CODEC, FlightPayload::from,
			UUIDUtil.STREAM_CODEC, FlightPayload::to,
			UUIDUtil.STREAM_CODEC, FlightPayload::maker,
			FreezeBox.CODEC, FlightPayload::box,
			BlockPos.STREAM_CODEC, FlightPayload::offset,
			ByteBufCodecs.BYTE_ARRAY, FlightPayload::movable,
			ByteBufCodecs.VAR_INT, FlightPayload::ticks,
			FlightPayload::new);

	@Override
	public Type<FlightPayload> type() {
		return TYPE;
	}
}

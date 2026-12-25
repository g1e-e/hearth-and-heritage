package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client: in which order the blocks a World Heart grab changes in one go should show up. The blocks are
 * ordinary block updates that come after this. A fast stretch grows by many blocks in one tick, and this lets the
 * client show it growing block by block instead.
 *
 * @param ticks  how long it takes until the last one
 * @param places packed block positions
 * @param when   for each of them, from 0 for right away to 255 for last
 */
public record GrabStepsPayload(int ticks, long[] places, byte[] when) implements CustomPacketPayload {
	/** Far more than one tick can change. */
	private static final int MAX_BLOCKS = 65536;

	public static final Type<GrabStepsPayload> TYPE = new Type<>(HearthAndHeritage.id("grab_steps"));
	public static final StreamCodec<RegistryFriendlyByteBuf, GrabStepsPayload> CODEC = StreamCodec.of((buf, payload) -> payload.write(buf), GrabStepsPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(ticks);
		buf.writeVarInt(places.length);
		for (long place : places) {
			buf.writeLong(place);
		}
		buf.writeBytes(when);
	}

	private static GrabStepsPayload read(FriendlyByteBuf buf) {
		int ticks = buf.readVarInt();
		int count = buf.readVarInt();
		if (count < 0 || count > MAX_BLOCKS) {
			throw new IllegalArgumentException("Too many changed blocks: " + count);
		}
		long[] places = new long[count];
		for (int i = 0; i < count; i++) {
			places[i] = buf.readLong();
		}
		byte[] when = new byte[count];
		buf.readBytes(when);
		return new GrabStepsPayload(ticks, places, when);
	}

	/** Whether this many can be sent at once. More simply all show up together. */
	public static boolean fits(int count) {
		return count > 0 && count <= MAX_BLOCKS;
	}

	public BlockPos place(int index) {
		return BlockPos.of(places[index]);
	}

	@Override
	public Type<GrabStepsPayload> type() {
		return TYPE;
	}
}

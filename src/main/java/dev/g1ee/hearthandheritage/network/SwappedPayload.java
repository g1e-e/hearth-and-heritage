package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/**
 * Server to client: two places have traded what they hold.
 *
 * @param box    what was swapped, before it moved
 * @param offset how far away it went
 * @param moved  entities that are somewhere else all at once; the client would glide them there otherwise
 * @param structures the same for structures of other mods that are no entities
 * @param added  where blocks that came out of moving structures ended up
 */
public record SwappedPayload(FreezeBox box, BlockPos offset, List<Moved> moved, List<Structure> structures, long[] added) implements CustomPacketPayload {
	public record Moved(int entity, Vec3 to, BlockPos step) {
		static final StreamCodec<FriendlyByteBuf, Moved> CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, Moved::entity,
				Vec3.STREAM_CODEC, Moved::to,
				BlockPos.STREAM_CODEC, Moved::step,
				Moved::new);
	}

	public record Structure(UUID id, BlockPos step) {
		static final StreamCodec<FriendlyByteBuf, Structure> CODEC = StreamCodec.composite(
				UUIDUtil.STREAM_CODEC, Structure::id,
				BlockPos.STREAM_CODEC, Structure::step,
				Structure::new);
	}

	public static final Type<SwappedPayload> TYPE = new Type<>(HearthAndHeritage.id("swapped"));
	public static final StreamCodec<FriendlyByteBuf, SwappedPayload> CODEC = StreamCodec.composite(
			FreezeBox.CODEC, SwappedPayload::box,
			BlockPos.STREAM_CODEC, SwappedPayload::offset,
			Moved.CODEC.apply(ByteBufCodecs.list()), SwappedPayload::moved,
			Structure.CODEC.apply(ByteBufCodecs.list()), SwappedPayload::structures,
			ByteBufCodecs.LONG_ARRAY, SwappedPayload::added,
			SwappedPayload::new);

	@Override
	public Type<SwappedPayload> type() {
		return TYPE;
	}
}

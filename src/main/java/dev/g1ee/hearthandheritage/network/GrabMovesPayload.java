package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Server to client: the blocks a World Heart grab moved in one tick, so the client can show them on their
 * way. The blocks themselves are ordinary block updates; without this payload they would just be elsewhere.
 *
 * @param grab   tells grabs apart
 * @param center where the center of gravity is
 * @param size   the radius of what has gathered around it
 * @param moves  blocks that went from one place to another
 * @param lifted blocks taken out of the world that have no new place yet
 * @param done   whether this was the last of the grab
 */
public record GrabMovesPayload(int grab, Vec3 center, float size, List<Move> moves, List<Lift> lifted, boolean done) implements CustomPacketPayload {
	/** Far more than one tick can move. */
	private static final int MAX_BLOCKS = 65536;

	/** @param id the block's number, the same as when it was lifted, if it was */
	public record Move(int id, BlockPos from, BlockPos to, BlockState state) {
	}

	/** @param id tells the blocks of one grab apart: several can come from the same place */
	public record Lift(int id, BlockPos from, BlockState state) {
	}

	public static final Type<GrabMovesPayload> TYPE = new Type<>(HearthAndHeritage.id("grab_moves"));
	public static final StreamCodec<RegistryFriendlyByteBuf, GrabMovesPayload> CODEC = StreamCodec.of((buf, payload) -> payload.write(buf), GrabMovesPayload::read);

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeVarInt(grab);
		Vec3.STREAM_CODEC.encode(buf, center);
		buf.writeFloat(size);
		buf.writeBoolean(done);
		BlockPos origin = BlockPos.containing(center);
		buf.writeVarInt(moves.size());
		for (Move move : moves) {
			buf.writeVarInt(move.id());
			writePos(buf, move.from(), origin);
			writePos(buf, move.to(), origin);
			buf.writeVarInt(Block.getId(move.state()));
		}
		buf.writeVarInt(lifted.size());
		for (Lift lift : lifted) {
			buf.writeVarInt(lift.id());
			writePos(buf, lift.from(), origin);
			buf.writeVarInt(Block.getId(lift.state()));
		}
	}

	private static GrabMovesPayload read(RegistryFriendlyByteBuf buf) {
		int grab = buf.readVarInt();
		Vec3 center = Vec3.STREAM_CODEC.decode(buf);
		float size = buf.readFloat();
		boolean done = buf.readBoolean();
		BlockPos origin = BlockPos.containing(center);
		int moveCount = readCount(buf);
		List<Move> moves = new ArrayList<>(moveCount);
		for (int i = 0; i < moveCount; i++) {
			moves.add(new Move(buf.readVarInt(), readPos(buf, origin), readPos(buf, origin), Block.stateById(buf.readVarInt())));
		}
		int liftCount = readCount(buf);
		List<Lift> lifted = new ArrayList<>(liftCount);
		for (int i = 0; i < liftCount; i++) {
			lifted.add(new Lift(buf.readVarInt(), readPos(buf, origin), Block.stateById(buf.readVarInt())));
		}
		return new GrabMovesPayload(grab, center, size, moves, lifted, done);
	}

	private static int readCount(RegistryFriendlyByteBuf buf) {
		int count = buf.readVarInt();
		if (count < 0 || count > MAX_BLOCKS) {
			throw new IllegalArgumentException("Too many moved blocks: " + count);
		}
		return count;
	}

	/** Relative to the center, which nearly always takes one byte for each axis. */
	private static void writePos(RegistryFriendlyByteBuf buf, BlockPos pos, BlockPos origin) {
		writeSigned(buf, pos.getX() - origin.getX());
		writeSigned(buf, pos.getY() - origin.getY());
		writeSigned(buf, pos.getZ() - origin.getZ());
	}

	private static BlockPos readPos(RegistryFriendlyByteBuf buf, BlockPos origin) {
		return origin.offset(readSigned(buf), readSigned(buf), readSigned(buf));
	}

	private static void writeSigned(RegistryFriendlyByteBuf buf, int value) {
		VarInt.write(buf, value << 1 ^ value >> 31);
	}

	private static int readSigned(RegistryFriendlyByteBuf buf) {
		int value = VarInt.read(buf);
		return value >>> 1 ^ -(value & 1);
	}

	@Override
	public Type<GrabMovesPayload> type() {
		return TYPE;
	}
}

package dev.g1ee.hearthandheritage.timefreeze;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** What another mod needs beyond the general rules, because it moves things in its own way. */
public interface FreezeSupport {
	/** Every tick a level has frozen boxes, on both sides, before anything in it ticks. */
	default void beforeTick(Level level, FrozenBoxes boxes) {
	}

	/** Whether a block outside every box is part of something frozen. */
	default boolean isFrozen(Level level, BlockPos pos, FrozenBoxes boxes) {
		return false;
	}

	/** The chunks that hold blocks like that. */
	default void forEachChunk(ServerLevel level, FrozenBoxes boxes, Consumer<ChunkPos> chunks) {
	}

	/** A block entity is about to be lifted out of the world. Its data has been saved already. */
	default void beforeLift(BlockEntity entity) {
	}

	/** Every block is in its new place. {@code moved} says where a block went, or null if it did not move. */
	default void afterSwap(ServerLevel level, Iterable<BlockPos> places, UnaryOperator<@Nullable BlockPos> moved) {
	}

	/** Whether a swap moves an entity that would not go by where its middle is; null leaves that rule. */
	default @Nullable Boolean goesAlong(Entity entity, UnaryOperator<@Nullable BlockPos> moved) {
		return null;
	}

	/** An entity is about to move by a whole number of blocks. */
	default void beforeMove(Entity entity, Vec3i by, UnaryOperator<@Nullable BlockPos> moved) {
	}

	/** Moves what is neither block nor entity. */
	default void swap(ServerLevel level, FreezeBox from, Vec3i by) {
	}
}

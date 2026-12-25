package dev.g1ee.hearthandheritage.timefreeze;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.function.Consumer;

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

	/**
	 * Before a swap moves anything. The place to take blocks out of a moving structure that is only partly
	 * inside, and to split up what the edge of the box cuts through.
	 */
	default void prepare(BoxSwap swap) {
	}

	/** A block of a structure is about to be taken out on its own, without those it works together with. */
	default void beforeTake(ServerLevel level, BlockPos pos) {
	}

	/** Whether a swap moves an entity that would not go by where its middle is; null leaves that rule. */
	default @Nullable Boolean goesAlong(Entity entity) {
		return null;
	}

	/** A block entity is about to be lifted out of the world. {@code data} is what will be loaded in the new place. */
	default void beforeLift(BlockEntity entity, CompoundTag data) {
	}

	/** An entity is about to move by a whole number of blocks. On both sides. */
	default void beforeMove(Entity entity, Vec3i step) {
	}

	/** On the client: {@link BoxSwap#jumped}. */
	default void jumped(Level level, UUID structure, Vec3i step) {
	}

	/** Every block and entity is in its new place. */
	default void afterSwap(BoxSwap swap) {
	}
}

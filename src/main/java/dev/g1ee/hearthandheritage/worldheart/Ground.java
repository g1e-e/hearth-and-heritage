package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import java.util.ArrayList;
import java.util.List;

/**
 * The real ground a grab is made of. {@link #take} digs blocks out of the surface around the place the
 * terrain was grabbed, as a wide shallow bowl, so nothing is ever created from nothing. Only blocks in
 * the {@code world_heart_ground} tag move; anything else, and the ground right under it, stays put.
 */
final class Ground {
	static final TagKey<Block> TAG = TagKey.create(Registries.BLOCK, HearthAndHeritage.id("world_heart_ground"));

	private static final int BOWL_RADIUS = 56;
	private static final int BOWL_DEPTH = 14;
	/** The bowl widens this many blocks for each block it deepens. */
	private static final int BOWL_SLOPE = 4;
	private static final int BURIED_RADIUS = 24;
	/** How far above or below the grabbed point a column's surface may be. */
	private static final int SURFACE_RANGE = 32;
	private static final double FOOTING_SQR = 2.5 * 2.5;
	private static final int NO_SURFACE = Integer.MIN_VALUE;

	/** Block columns and depths around the center in the order they are dug: near and shallow first. */
	private static final int[] BOWL = bowl();
	private static final int[] BURIED = buried();

	/** @param depth how far below the surface it was, which decides where in the new terrain it goes */
	record Taken(BlockState state, int depth) {
	}

	private final ServerLevel level;
	private final ServerPlayer player;
	/** Blocks that belong to the new terrain, which must not be dug up to build the rest of it. */
	private final LongSet claimed;
	/** Terrain from earlier grabs. It is only dug up again once there is no other ground in reach. */
	private final LongSet shaped;
	private final Long2BooleanOpenHashMap loadedChunks = new Long2BooleanOpenHashMap();
	private final Long2IntOpenHashMap surfaces = new Long2IntOpenHashMap();
	private BlockPos center = BlockPos.ZERO;
	private double keep;
	private int bowlIndex;
	private boolean digShaped;
	private int buriedIndex;

	Ground(ServerLevel level, ServerPlayer player, LongSet claimed, LongSet shaped) {
		this.level = level;
		this.player = player;
		this.claimed = claimed;
		this.shaped = shaped;
	}

	private static int pack(int x, int y, int z) {
		return (x + 64) << 16 | (y + 64) << 8 | (z + 64);
	}

	private static int[] sorted(List<int[]> entries) {
		entries.sort((a, b) -> Integer.compare(a[0], b[0]));
		return entries.stream().mapToInt(entry -> entry[1]).toArray();
	}

	private static int[] bowl() {
		List<int[]> entries = new ArrayList<>();
		for (int x = -BOWL_RADIUS; x <= BOWL_RADIUS; x++) {
			for (int z = -BOWL_RADIUS; z <= BOWL_RADIUS; z++) {
				double across = Math.sqrt(x * x + z * z);
				for (int depth = 0; depth < BOWL_DEPTH && across + depth * BOWL_SLOPE <= BOWL_RADIUS; depth++) {
					entries.add(new int[]{(int) (16 * (across + depth * BOWL_SLOPE)), pack(x, depth, z)});
				}
			}
		}
		return sorted(entries);
	}

	private static int[] buried() {
		List<int[]> entries = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(-BURIED_RADIUS, -BURIED_RADIUS, -BURIED_RADIUS, BURIED_RADIUS, BURIED_RADIUS, BURIED_RADIUS)) {
			int sqr = pos.getX() * pos.getX() + pos.getY() * pos.getY() + pos.getZ() * pos.getZ();
			if (sqr <= BURIED_RADIUS * BURIED_RADIUS) {
				entries.add(new int[]{sqr, pack(pos.getX(), pos.getY(), pos.getZ())});
			}
		}
		return sorted(entries);
	}

	// --- block rules ------------------------------------------------------------------------------

	/** Natural ground that can be moved: never anything with contents, unbreakable, or not a whole block. */
	static boolean isGround(ServerLevel level, BlockPos pos, BlockState state) {
		return state.is(TAG) && !state.hasBlockEntity() && state.getDestroySpeed(level, pos) >= 0.0F && state.isCollisionShapeFullBlock(level, pos);
	}

	private static boolean isPlant(BlockState state) {
		return state.getBlock() instanceof VegetationBlock && !(state.getBlock() instanceof CropBlock);
	}

	/** Whether terrain may move through this block, sweeping it away: air, fluids, grass, wild plants. */
	static boolean isOpen(BlockState state) {
		return !state.hasBlockEntity() && (state.isAir() || state.canBeReplaced() || isPlant(state));
	}

	/** Sand and gravel would fall right back down, so they are pressed into stone. */
	private static BlockState pressed(BlockState state) {
		if (state.getBlock() instanceof FallingBlock) {
			if (state.is(Blocks.SAND)) {
				return Blocks.SANDSTONE.defaultBlockState();
			}
			return (state.is(Blocks.RED_SAND) ? Blocks.RED_SANDSTONE : Blocks.ANDESITE).defaultBlockState();
		}
		return state;
	}

	/** Whether the block's chunk is loaded and changes to it reach the players. */
	boolean isLoaded(int x, int z) {
		return loadedChunks.computeIfAbsent(ChunkPos.pack(x >> 4, z >> 4),
				chunk -> level.getChunkSource().hasChunk(x >> 4, z >> 4) && level.shouldTickBlocksAt(chunk));
	}

	/** Chunks can unload between ticks. */
	void newTick() {
		loadedChunks.clear();
	}

	// --- digging ----------------------------------------------------------------------------------

	/**
	 * Digs around this point from now on.
	 *
	 * @param keep radius around it that is left standing, for the new terrain to rest on
	 */
	void moveTo(BlockPos center, double keep) {
		this.center = center;
		this.keep = keep;
		surfaces.clear();
		bowlIndex = 0;
		digShaped = false;
		buriedIndex = 0;
	}

	BlockPos center() {
		return center;
	}

	/** Digs up to this many blocks out of the world. Returns fewer when there is no more ground in reach. */
	List<Taken> take(int count) {
		List<Taken> taken = new ArrayList<>(count);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		while (taken.size() < count) {
			if (bowlIndex >= BOWL.length) {
				if (digShaped) {
					break;
				}
				digShaped = true;
				bowlIndex = 0;
				surfaces.clear();
			}
			int packed = BOWL[bowlIndex++];
			int dx = (packed >> 16) - 64;
			int depth = (packed >> 8 & 0xFF) - 64;
			int dz = (packed & 0xFF) - 64;
			int x = center.getX() + dx;
			int z = center.getZ() + dz;
			if (dx * dx + dz * dz <= keep * keep || !isLoaded(x, z)) {
				continue;
			}
			long column = ChunkPos.pack(x, z);
			int surface;
			if (surfaces.containsKey(column)) {
				surface = surfaces.get(column);
			} else {
				surface = findSurface(pos, x, z);
				if (!digShaped && surface != NO_SURFACE && shaped.contains(BlockPos.asLong(x, surface, z))) {
					surface = NO_SURFACE;
				}
				surfaces.put(column, surface);
			}
			if (surface != NO_SURFACE) {
				tryTake(pos.set(x, surface - depth, z), depth, taken);
			}
		}
		// A ceiling, or a place with no open ground around: hollow it out from inside instead.
		while (taken.size() < count && buriedIndex < BURIED.length) {
			int packed = BURIED[buriedIndex++];
			int dx = (packed >> 16) - 64;
			int dy = (packed >> 8 & 0xFF) - 64;
			int dz = (packed & 0xFF) - 64;
			pos.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
			if (dx * dx + dy * dy + dz * dz > (keep + 1) * (keep + 1) && isLoaded(pos.getX(), pos.getZ())) {
				BlockState above = level.getBlockState(pos.above());
				if (isOpen(above) || isGround(level, pos.above(), above)) {
					dig(pos, BOWL_DEPTH, taken);
				}
			}
		}
		return taken;
	}

	/** The top of the ground in this column near the center's height, if nothing is standing on it. */
	private int findSurface(BlockPos.MutableBlockPos pos, int x, int z) {
		int y = center.getY();
		BlockState state = level.getBlockState(pos.set(x, y, z));
		if (isGround(level, pos, state)) {
			while (isGround(level, pos.setY(y + 1), level.getBlockState(pos))) {
				if (++y > center.getY() + SURFACE_RANGE) {
					return NO_SURFACE;
				}
			}
			return isOpen(level.getBlockState(pos)) ? y : NO_SURFACE;
		}
		while (isOpen(state)) {
			if (--y < center.getY() - SURFACE_RANGE) {
				return NO_SURFACE;
			}
			state = level.getBlockState(pos.setY(y));
		}
		return isGround(level, pos, state) ? y : NO_SURFACE;
	}

	private void tryTake(BlockPos.MutableBlockPos pos, int depth, List<Taken> taken) {
		BlockPos above = pos.above();
		BlockState aboveState = level.getBlockState(above);
		if (isOpen(aboveState) && !aboveState.getFluidState().is(FluidTags.LAVA)) {
			dig(pos, depth, taken);
		}
	}

	private void dig(BlockPos pos, int depth, List<Taken> taken) {
		BlockState state = level.getBlockState(pos);
		double x = pos.getX() + 0.5 - player.getX();
		double z = pos.getZ() + 0.5 - player.getZ();
		if (claimed.contains(pos.asLong()) || !isGround(level, pos, state) || x * x + z * z < FOOTING_SQR || !level.mayInteract(player, pos)) {
			return;
		}
		BlockPos above = pos.above();
		BlockState aboveState = level.getBlockState(above);
		FluidState fluid = aboveState.getFluidState();
		if (!aboveState.isAir() && fluid.isEmpty() && isOpen(aboveState)) {
			level.setBlock(above, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		}
		// Under water, water takes its place right away rather than having to flow in.
		BlockState left = fluid.is(FluidTags.WATER) && fluid.isSource() ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
		if (level.setBlock(pos, left, Block.UPDATE_CLIENTS)) {
			taken.add(new Taken(pressed(state), depth));
		}
	}
}

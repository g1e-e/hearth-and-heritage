package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ConcretePowderBlock;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The real matter a grab is made of. {@link #take} digs blocks out of the surface around the place the
 * terrain was grabbed, as a wide shallow bowl, so nothing is ever created from nothing. Everything moves,
 * builds, trees and chests included, except the {@code world_heart_immovable} tag: bedrock and the inside
 * of portals. Blocks keep their state and their block entity data.
 */
final class Ground {
	static final TagKey<Block> IMMOVABLE = TagKey.create(Registries.BLOCK, HearthAndHeritage.id("world_heart_immovable"));

	private static final int BOWL_RADIUS = 56;
	private static final int BOWL_DEPTH = 14;
	/** The bowl widens this many blocks for each block it deepens. */
	private static final int BOWL_SLOPE = 4;
	private static final int BURIED_RADIUS = 24;
	/** How far above or below the grabbed point a column's surface may be. */
	private static final int SURFACE_RANGE = 32;
	private static final double FOOTING_SQR = 2.5 * 2.5;
	/** Random spots tried for each thing that has to go on the outside. */
	private static final int PLACE_TRIES = 48;
	private static final Direction[] SIDES = {Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.DOWN};
	private static final int NO_SURFACE = Integer.MIN_VALUE;

	/** Block columns and depths around the center in the order they are dug: near and shallow first. */
	private static final int[] BOWL = bowl();
	private static final int[] BURIED = buried();

	/**
	 * A block on its way into the new terrain.
	 *
	 * @param data  its block entity's data (contents, text and so on), if it has one
	 * @param depth how far below the surface it was, which decides where in the new terrain it goes;
	 *              blocks with data come first, so chests end up on top where they can be found
	 */
	record Taken(BlockState state, @Nullable CompoundTag data, int depth) {
	}

	/** A torch, sign or the like that was lifted off, to be put back on the new terrain. */
	record Loose(BlockState state, @Nullable CompoundTag data, BlockPos from) {
	}

	private final ServerLevel level;
	private final ServerPlayer player;
	/** Blocks that belong to the new terrain, which must not be dug up to build the rest of it. */
	private final LongSet claimed;
	/** Terrain from earlier grabs. It is only dug up again once there is no other ground in reach. */
	private final LongSet shaped;
	private final Long2BooleanOpenHashMap loadedChunks = new Long2BooleanOpenHashMap();
	private final List<Loose> loose = new ArrayList<>();
	/** Per column, the height to dig at next. */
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

	/** States that need something to hold on to, or would fall. */
	private static final Map<BlockState, Boolean> LOOSE = new IdentityHashMap<>();

	static boolean isImmovable(BlockState state) {
		return state.is(IMMOVABLE);
	}

	/** Whether terrain may move through this block, sweeping it away: air, fluids, grass. */
	static boolean isOpen(BlockState state) {
		return !state.hasBlockEntity() && (state.isAir() || state.canBeReplaced());
	}

	/** Torches, signs, doors, crops, anvils: blocks that cannot be just anywhere inside the terrain. */
	static boolean isLoose(ServerLevel level, BlockState state) {
		if (isOpen(state) || isImmovable(state)) {
			return false;
		}
		// Above the build height there is nothing around to hold on to.
		return LOOSE.computeIfAbsent(state, s -> isPartOfTwo(s) || falls(s) || !s.canSurvive(level, new BlockPos(0, level.getMaxY() + 16, 0)));
	}

	/** Doors, beds, tall flowers and extended pistons. */
	private static boolean isPartOfTwo(BlockState state) {
		return state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) || state.hasProperty(BlockStateProperties.BED_PART) || state.is(Blocks.PISTON_HEAD);
	}

	private static boolean falls(BlockState state) {
		return state.getBlock() instanceof Fallable && pressed(state) == state;
	}

	/** Sand, gravel and concrete powder would fall right back down, so they are pressed into something solid. */
	private static BlockState pressed(BlockState state) {
		if (state.is(Blocks.SAND)) {
			return Blocks.SANDSTONE.defaultBlockState();
		}
		if (state.is(Blocks.RED_SAND)) {
			return Blocks.RED_SANDSTONE.defaultBlockState();
		}
		if (state.is(Blocks.GRAVEL)) {
			return Blocks.ANDESITE.defaultBlockState();
		}
		if (state.getBlock() instanceof ConcretePowderBlock) {
			Identifier powder = BuiltInRegistries.BLOCK.getKey(state.getBlock());
			return BuiltInRegistries.BLOCK.getOptional(powder.withPath(path -> path.replace("_powder", ""))).map(Block::defaultBlockState).orElse(state);
		}
		return state;
	}

	/** The state it has once moved: only what tied it to its old place changes. */
	private static BlockState moved(BlockState state) {
		state = pressed(state);
		if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
			state = state.setValue(BlockStateProperties.WATERLOGGED, false); // the water stays behind
		}
		if (state.hasProperty(BlockStateProperties.PERSISTENT)) {
			state = state.setValue(BlockStateProperties.PERSISTENT, true); // leaves away from their tree would decay
		}
		if (state.hasProperty(BlockStateProperties.CHEST_TYPE)) {
			state = state.setValue(BlockStateProperties.CHEST_TYPE, ChestType.SINGLE); // each half keeps its own contents
		}
		if (state.hasProperty(BlockStateProperties.EXTENDED)) {
			state = state.setValue(BlockStateProperties.EXTENDED, false);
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
			digColumn(pos, x, z, depth, taken);
		}
		// A ceiling, or a place with no open ground around: hollow it out from inside instead.
		while (taken.size() < count && buriedIndex < BURIED.length) {
			int packed = BURIED[buriedIndex++];
			int dx = (packed >> 16) - 64;
			int dy = (packed >> 8 & 0xFF) - 64;
			int dz = (packed & 0xFF) - 64;
			pos.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
			if (dx * dx + dy * dy + dz * dz > (keep + 1) * (keep + 1) && isLoaded(pos.getX(), pos.getZ())) {
				BlockState state = level.getBlockState(pos);
				if (!isOpen(state) && !isLoose(level, state) && !isNewTerrain(pos) && mayDig(pos, state)) {
					remove(pos.immutable(), state, BOWL_DEPTH, taken);
				}
			}
		}
		return taken;
	}

	/** Where to start digging in this column: at the very top, or in a cave, at the ground near the center's height. */
	private int findSurface(BlockPos.MutableBlockPos pos, int x, int z) {
		int limit = center.getY() + SURFACE_RANGE;
		int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
		if (top <= limit) {
			return top;
		}
		int y = center.getY();
		while (!isOpen(level.getBlockState(pos.set(x, y, z)))) {
			if (++y > limit) {
				return NO_SURFACE;
			}
		}
		return y;
	}

	private boolean isNewTerrain(BlockPos pos) {
		long packed = pos.asLong();
		return claimed.contains(packed) || !digShaped && shaped.contains(packed);
	}

	private boolean mayDig(BlockPos pos, BlockState state) {
		double x = pos.getX() + 0.5 - player.getX();
		double z = pos.getZ() + 0.5 - player.getZ();
		return !isImmovable(state) && x * x + z * z >= FOOTING_SQR && level.mayInteract(player, pos);
	}

	/** Takes the topmost block of this column, so nothing is left hanging over a hole. */
	private void digColumn(BlockPos.MutableBlockPos pos, int x, int z, int depth, List<Taken> taken) {
		long column = ChunkPos.pack(x, z);
		int y = surfaces.containsKey(column) ? surfaces.get(column) : findSurface(pos, x, z);
		boolean holdsTerrain = false;
		int bottom = Math.max(level.getMinY(), center.getY() - SURFACE_RANGE);
		for (; y != NO_SURFACE && y >= bottom; y--) {
			BlockState state = level.getBlockState(pos.set(x, y, z));
			if (isOpen(state)) {
				if (state.getFluidState().is(FluidTags.LAVA)) {
					break; // do not open the bottom of a lava lake
				}
				holdsTerrain = false;
			} else if (isNewTerrain(pos)) {
				holdsTerrain = true;
			} else if (holdsTerrain || !mayDig(pos, state)) {
				break;
			} else if (isLoose(level, state)) {
				lift(pos.immutable(), state);
			} else {
				surfaces.put(column, y - 1);
				remove(pos.immutable(), state, depth, taken);
				return;
			}
		}
		surfaces.put(column, NO_SURFACE);
	}

	private @Nullable CompoundTag dataAt(BlockPos pos) {
		BlockEntity entity = level.getBlockEntity(pos);
		return entity == null ? null : entity.saveWithFullMetadata(level.registryAccess());
	}

	private void remove(BlockPos pos, BlockState state, int depth, List<Taken> taken) {
		CompoundTag data = dataAt(pos);
		BlockPos above = pos.above();
		BlockState aboveState = level.getBlockState(above);
		FluidState fluid = aboveState.getFluidState();
		if (!aboveState.isAir() && fluid.isEmpty() && isOpen(aboveState)) {
			level.setBlock(above, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		}
		// Under water, water takes its place right away rather than having to flow in.
		boolean flooded = fluid.is(FluidTags.WATER) && fluid.isSource() || state.getFluidState().is(FluidTags.WATER);
		clear(pos, state, (flooded ? Blocks.WATER : Blocks.AIR).defaultBlockState());
		taken.add(new Taken(moved(state), data, data == null ? depth : -1));
	}

	/** Takes a block away without spilling its contents, after lifting off everything that hung on it. */
	private void clear(BlockPos pos, BlockState state, BlockState left) {
		int quiet = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;
		level.setBlock(pos, left, quiet | Block.UPDATE_KNOWN_SHAPE);
		for (Direction direction : Direction.values()) {
			BlockPos side = pos.relative(direction);
			if (isLoaded(side.getX(), side.getZ())) {
				BlockState sideState = level.getBlockState(side);
				if (isLoose(level, sideState) && !sideState.canSurvive(level, side)) {
					lift(side, sideState);
				}
			}
		}
		state.updateIndirectNeighbourShapes(level, pos, quiet);
		left.updateNeighbourShapes(level, pos, quiet);
		left.updateIndirectNeighbourShapes(level, pos, quiet);
	}

	/** Takes off something that cannot be inside the terrain. Doors, beds and the like drop as items right away. */
	void lift(BlockPos pos, BlockState state) {
		if (isPartOfTwo(state)) {
			level.destroyBlock(pos, true, player);
			return;
		}
		loose.add(new Loose(moved(state), dataAt(pos), pos));
		clear(pos, state, state.getFluidState().createLegacyBlock());
	}

	// --- putting back -----------------------------------------------------------------------------

	/** Puts a moved block down with everything it held. */
	void put(BlockPos pos, BlockState state, @Nullable CompoundTag data) {
		if (state.getBlock() instanceof CrossCollisionBlock || state.getBlock() instanceof WallBlock || state.getBlock() instanceof StairBlock) {
			state = Block.updateFromNeighbourShapes(state, level, pos); // fences and walls join their new neighbours
		}
		level.setBlock(pos, state, Block.UPDATE_CLIENTS);
		BlockEntity entity = data == null ? null : level.getBlockEntity(pos);
		if (entity != null) {
			load(entity, data);
			entity.setChanged();
		}
	}

	private void load(BlockEntity entity, CompoundTag data) {
		try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(entity.problemPath(), HearthAndHeritage.LOGGER)) {
			entity.loadWithComponents(TagValueInput.create(reporter, level.registryAccess(), data));
		}
	}

	/** Puts everything that was lifted off onto the outside of the new terrain. What finds no place drops as an item. */
	void putBackLoose(LongList terrain, LongSet occupied) {
		newTick();
		RandomSource random = level.getRandom();
		for (Loose thing : loose) {
			boolean done = false;
			for (int i = 0; i < PLACE_TRIES && !done && !terrain.isEmpty(); i++) {
				BlockPos on = BlockPos.of(terrain.getLong(random.nextInt(terrain.size())));
				for (Direction direction : SIDES) {
					if (putOn(on.relative(direction), thing, occupied)) {
						done = true;
						break;
					}
				}
			}
			if (!done) {
				drop(thing);
			}
		}
		loose.clear();
	}

	private boolean putOn(BlockPos pos, Loose thing, LongSet occupied) {
		if (level.isOutsideBuildHeight(pos) || !isLoaded(pos.getX(), pos.getZ()) || occupied.contains(pos.asLong())) {
			return false;
		}
		BlockState there = level.getBlockState(pos);
		if (!isOpen(there) || !there.getFluidState().isEmpty() || !level.mayInteract(player, pos)
				|| falls(thing.state()) && !level.getBlockState(pos.below()).isCollisionShapeFullBlock(level, pos.below())) {
			return false;
		}
		List<BlockState> ways = new ArrayList<>(List.of(thing.state()));
		if (thing.state().hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
			for (Direction facing : Direction.Plane.HORIZONTAL) {
				ways.add(thing.state().setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
			}
		}
		for (BlockState state : ways) {
			if (state.canSurvive(level, pos)) {
				put(pos, state, thing.data());
				shaped.add(pos.asLong());
				return true;
			}
		}
		return false;
	}

	/** Drops it as an item, which keeps its data too. */
	private void drop(Loose thing) {
		BlockPos pos = thing.from();
		BlockEntity entity = thing.data() == null ? null : BlockEntity.loadStatic(pos, thing.state(), thing.data(), level.registryAccess());
		ItemStack stack = entity == null ? ItemStack.EMPTY : new ItemStack(thing.state().getBlock());
		if (stack.isEmpty()) {
			Block.dropResources(thing.state(), level, pos);
			return;
		}
		try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(entity.problemPath(), HearthAndHeritage.LOGGER)) {
			TagValueOutput output = TagValueOutput.createWithContext(reporter, level.registryAccess());
			entity.saveCustomOnly(output);
			entity.removeComponentsFromTag(output);
			BlockItem.setBlockEntityData(stack, entity.getType(), output);
			stack.applyComponents(entity.collectComponents());
		}
		Block.popResource(level, pos, stack);
	}
}

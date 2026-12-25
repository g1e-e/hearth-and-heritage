package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.compat.MovingBlocks;
import dev.g1ee.hearthandheritage.network.GrabMovesPayload;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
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
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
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
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The world's blocks as a grab sees them. {@link #pull} drags the blocks around the center of gravity out
 * of the world, so nothing is ever created from nothing. Everything moves, builds, trees and chests
 * included, except the {@code world_heart_immovable} tag: bedrock and the inside of portals. Blocks keep
 * their state and their block entity data. That goes for {@link MovingBlocks} too.
 */
final class Ground {
	static final TagKey<Block> IMMOVABLE = TagKey.create(Registries.BLOCK, HearthAndHeritage.id("world_heart_immovable"));

	static final int MAX_RADIUS = 32;
	/** Around a player of normal size, what they stand on stays. */
	private static final double FOOTING = 2.5;
	/** How far to the side a falling block looks for a place, and how far it rolls down a slope. */
	private static final int LANDING_REACH = 8;
	private static final int ROLL = 32;
	/** Random spots tried for each thing that has to go on the outside. */
	private static final int PLACE_TRIES = 48;
	private static final Direction[] SIDES = {Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.DOWN};
	/** Block columns around the center and how many blocks to take from each, in order: near and shallow first. */
	private static final int[] PULL_ORDER = pullOrder();

	/**
	 * A block on its way into the new terrain.
	 *
	 * @param id   its number in this grab, for showing it on its way
	 * @param age  counts up from the first block that was picked up
	 * @param from where it was taken from
	 * @param data its block entity's data (contents, text and so on), if it has one
	 */
	record Taken(int id, int age, BlockPos from, BlockState state, @Nullable CompoundTag data) {
		/**
		 * What goes on top, lowest first: blocks with data, so chests can be found, then what grows on
		 * the surface, then soil, then stone.
		 */
		int layer() {
			if (data != null) {
				return 0;
			}
			if (state.is(BlockTags.GRASS_BLOCKS) || state.is(BlockTags.NYLIUM) || state.is(BlockTags.LEAVES)) {
				return 1;
			}
			return state.is(BlockTags.MINEABLE_WITH_PICKAXE) ? 3 : 2;
		}
	}

	/** A torch, sign or the like that was lifted off, to be put back on the new terrain. */
	record Loose(int id, BlockState state, @Nullable CompoundTag data, BlockPos from) {
	}

	private final ServerLevel level;
	private final ServerPlayer player;
	/** The blocks held around the center. */
	private final LongSet held;
	/** Blocks that just fell off and are left alone for now. */
	private final LongSet dropped;
	/** Gets the shape of every block that is dug up, by where it was. */
	private final Long2ObjectMap<VoxelShape> hollowed;
	private final Long2BooleanOpenHashMap loadedChunks = new Long2BooleanOpenHashMap();
	private final List<Loose> loose = new ArrayList<>();
	/** How many of those {@link #newlyLifted} has returned. */
	private int reported;
	private int lastId;
	/** Per column, the height to dig at next. */
	private final Long2IntOpenHashMap digAt = new Long2IntOpenHashMap();

	Ground(ServerLevel level, ServerPlayer player, LongSet held, LongSet dropped, Long2ObjectMap<VoxelShape> hollowed) {
		this.level = level;
		this.player = player;
		this.held = held;
		this.dropped = dropped;
		this.hollowed = hollowed;
	}

	private static int pack(int x, int y, int z) {
		return (x + 64) << 16 | (y + 64) << 8 | (z + 64);
	}

	private static int[] pullOrder() {
		List<int[]> entries = new ArrayList<>();
		for (int x = -MAX_RADIUS; x <= MAX_RADIUS; x++) {
			for (int z = -MAX_RADIUS; z <= MAX_RADIUS; z++) {
				double across = Math.sqrt(x * x + z * z);
				for (int depth = 0; across + depth <= MAX_RADIUS; depth++) {
					entries.add(new int[]{(int) (16 * (across + 2.0 * depth)), pack(x, 0, z)});
				}
			}
		}
		entries.sort((a, b) -> Integer.compare(a[0], b[0]));
		return entries.stream().mapToInt(entry -> entry[1]).toArray();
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
	static BlockState moved(BlockState state) {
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

	/** Drags blocks within the radius of the center out of the world, the topmost of each column first. */
	void pull(Vec3 center, double radius, int count, List<Taken> into) {
		digAt.clear();
		int wanted = into.size() + count;
		pullMoving(center, radius, wanted, into);
		int centerX = Mth.floor(center.x);
		int centerZ = Mth.floor(center.z);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int packed : PULL_ORDER) {
			if (into.size() >= wanted) {
				return;
			}
			int dx = (packed >> 16) - 64;
			int dz = (packed & 0xFF) - 64;
			double across = Math.sqrt(dx * dx + dz * dz);
			if (across > radius || !isLoaded(centerX + dx, centerZ + dz)) {
				continue;
			}
			double half = Math.sqrt(radius * radius - across * across);
			digColumn(pos, centerX + dx, centerZ + dz, Mth.floor(center.y + half), Mth.floor(center.y - half), into);
		}
	}

	/** The same for contraptions, trains and physics structures of other mods, nearest first. What they lose is gone from them. */
	private void pullMoving(Vec3 center, double radius, int wanted, List<Taken> into) {
		List<MovingBlocks.Found> blocks = new ArrayList<>();
		MovingBlocks.find(level, center, radius, block -> {
			if (mayTake(BlockPos.containing(block.at()), block.at(), block.state())) {
				blocks.add(block);
			}
		});
		blocks.sort(Comparator.comparingDouble(block -> block.at().distanceToSqr(center)));
		for (MovingBlocks.Found block : blocks) {
			if (into.size() >= wanted) {
				break;
			}
			BlockPos stored = block.stored();
			if (stored == null) {
				block.take().forEach(piece -> takePiece(piece, into));
				continue;
			}
			BlockState state = level.getBlockState(stored); // may have come off with one before it
			if (isLoose(level, state)) {
				lift(stored, state);
			} else if (!isOpen(state)) {
				into.add(remove(stored, state, 0));
			}
		}
		MovingBlocks.finish();
	}

	private void takePiece(MovingBlocks.Piece piece, List<Taken> into) {
		BlockPos from = BlockPos.containing(piece.from());
		if (isPartOfTwo(piece.state())) {
			Block.dropResources(piece.state(), level, from);
		} else if (isLoose(level, piece.state())) {
			loose.add(new Loose(++lastId, moved(piece.state()), piece.data(), from));
		} else if (!isOpen(piece.state())) {
			into.add(new Taken(++lastId, lastId, from, moved(piece.state()), piece.data()));
		}
	}

	boolean mayDig(BlockPos pos, BlockState state) {
		return mayTake(pos, Vec3.atCenterOf(pos), state);
	}

	private boolean mayTake(BlockPos pos, Vec3 middle, BlockState state) {
		double x = middle.x - player.getX();
		double z = middle.z - player.getZ();
		return !isImmovable(state) && x * x + z * z >= Mth.square(FOOTING * Math.max(1.0, player.getScale())) && level.mayInteract(player, pos);
	}

	/** Takes the topmost block of this column between two heights. */
	private void digColumn(BlockPos.MutableBlockPos pos, int x, int z, int top, int bottom, List<Taken> into) {
		long column = ChunkPos.pack(x, z);
		int y = digAt.getOrDefault(column, Math.min(top, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1));
		boolean holdsDropped = false;
		for (; y >= bottom; y--) {
			BlockState state = level.getBlockState(pos.set(x, y, z));
			if (isOpen(state)) {
				if (state.getFluidState().is(FluidTags.LAVA)) {
					break; // do not open the bottom of a lava lake
				}
				holdsDropped = false;
			} else if (dropped.contains(pos.asLong())) {
				holdsDropped = true; // what is under it stays too
			} else if (held.contains(pos.asLong())) {
				holdsDropped = false;
			} else if (holdsDropped || !mayDig(pos, state)) {
				break;
			} else if (isLoose(level, state)) {
				lift(pos.immutable(), state);
			} else {
				digAt.put(column, y - 1);
				hollowed.putIfAbsent(pos.asLong(), state.getCollisionShape(level, pos));
				into.add(remove(pos.immutable(), state, 0));
				return;
			}
		}
		digAt.put(column, Integer.MIN_VALUE);
	}

	/** Takes a held block back out of the world so it can go somewhere else, or null if it is no longer there. */
	@Nullable Taken takeBack(BlockPos pos, int age) {
		BlockState state = level.getBlockState(pos);
		return isOpen(state) || isImmovable(state) || isLoose(level, state) ? null : remove(pos, state, age);
	}

	@Nullable CompoundTag dataAt(BlockPos pos) {
		BlockEntity entity = level.getBlockEntity(pos);
		return entity == null ? null : entity.saveWithFullMetadata(level.registryAccess());
	}

	/** @param age when it was first picked up, or 0 for just now */
	private Taken remove(BlockPos pos, BlockState state, int age) {
		MovingBlocks.beforeRemoval(level, pos);
		if (level.getBlockState(pos).is(state.getBlock())) {
			state = level.getBlockState(pos);
		}
		CompoundTag data = dataAt(pos);
		BlockPos above = pos.above();
		BlockState aboveState = level.getBlockState(above);
		FluidState fluid = aboveState.getFluidState();
		if (!aboveState.isAir() && fluid.isEmpty() && isOpen(aboveState)) {
			level.setBlock(above, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		}
		BlockPos from = MovingBlocks.toWorld(level, pos); // before Sable moves or removes the structure
		// Under water, water takes its place right away rather than having to flow in.
		boolean flooded = fluid.is(FluidTags.WATER) && fluid.isSource() || state.getFluidState().is(FluidTags.WATER);
		clear(pos, state, (flooded ? Blocks.WATER : Blocks.AIR).defaultBlockState());
		return new Taken(++lastId, age == 0 ? lastId : age, from, moved(state), data);
	}

	/** Takes a block away without spilling its contents, after lifting off everything that hung on it. */
	private void clear(BlockPos pos, BlockState state, BlockState left) {
		int quiet = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;
		level.setBlock(pos, left, quiet | Block.UPDATE_KNOWN_SHAPE);
		MovingBlocks.afterRemoval(level, pos, state);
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
		MovingBlocks.beforeRemoval(level, pos);
		loose.add(new Loose(++lastId, moved(state), dataAt(pos), MovingBlocks.toWorld(level, pos)));
		clear(pos, state, state.getFluidState().createLegacyBlock());
	}

	// --- putting back -----------------------------------------------------------------------------

	/** Whether a block can go here. Something loose has to {@link #makeRoom} first. */
	boolean canFill(BlockPos pos, LongSet occupied) {
		if (occupied.contains(pos.asLong()) || level.isOutsideBuildHeight(pos) || !isLoaded(pos.getX(), pos.getZ()) || !level.mayInteract(player, pos)) {
			return false;
		}
		BlockState state = level.getBlockState(pos);
		return isOpen(state) || isLoose(level, state);
	}

	void makeRoom(BlockPos pos) {
		BlockState there = level.getBlockState(pos);
		if (isLoose(level, there)) {
			lift(pos, there);
		}
	}

	/** Whether a block falls through here. */
	private boolean isPassable(BlockPos pos) {
		if (held.contains(pos.asLong())) {
			return true;
		}
		BlockState state = level.getBlockState(pos);
		return isOpen(state) || isLoose(level, state);
	}

	/**
	 * Where a block that falls from here comes to rest, or null when there is nothing under it.
	 *
	 * @param heldSize the radius of what is held, for finding a way around it
	 */
	@Nullable BlockPos landing(BlockPos start, Vec3 center, double heldSize, LongSet occupied) {
		BlockPos under = roll(start, occupied);
		if (under != null) {
			return under;
		}
		// Off the side of the mass, each block its own way.
		double turn = (Mth.getSeed(start) & 0xFFFF) / 65536.0 * Math.PI * 2.0;
		for (int out = 1; out <= LANDING_REACH * 2; out++) {
			double away = heldSize + out;
			BlockPos beside = BlockPos.containing(center.x + Math.cos(turn) * away, center.y, center.z + Math.sin(turn) * away);
			BlockPos found = roll(beside, occupied);
			if (found == null && isLoaded(beside.getX(), beside.getZ())) {
				// Inside a hill or under a roof: on top of it.
				found = roll(beside.atY(level.getHeight(Heightmap.Types.WORLD_SURFACE, beside.getX(), beside.getZ())), occupied);
			}
			if (found != null) {
				return found;
			}
			turn += 2.4; // a different side every time
		}
		return null;
	}

	/** Falls, and rolls on as long as there is a drop beside it, so blocks spread out instead of stacking up. */
	private @Nullable BlockPos roll(BlockPos start, LongSet occupied) {
		BlockPos.MutableBlockPos pos = start.mutable();
		int side = (int) (Mth.getSeed(start) >> 20 & 3);
		for (int i = 0; i < ROLL; i++) {
			if (!isLoaded(pos.getX(), pos.getZ()) || !isPassable(pos)) {
				return null;
			}
			do {
				pos.move(Direction.DOWN);
				if (level.isOutsideBuildHeight(pos)) {
					return null;
				}
			} while (isPassable(pos));
			pos.move(Direction.UP);
			boolean rolled = false;
			for (int j = 0; j < 4 && !rolled; j++) {
				BlockPos beside = pos.relative(Direction.from2DDataValue(side + j));
				if (isLoaded(beside.getX(), beside.getZ()) && isPassable(beside) && isPassable(beside.below())) {
					pos.set(beside);
					rolled = true;
				}
			}
			if (!rolled) {
				break;
			}
		}
		return !held.contains(pos.asLong()) && canFill(pos, occupied) ? pos.immutable() : null;
	}

	/** Puts a moved block down with everything it held. */
	void put(BlockPos pos, BlockState state, @Nullable CompoundTag data) {
		if (state.getBlock() instanceof CrossCollisionBlock || state.getBlock() instanceof WallBlock || state.getBlock() instanceof StairBlock) {
			state = Block.updateFromNeighbourShapes(state, level, pos); // fences and walls join their new neighbours
		}
		// These would join their neighbours when placed, and loading their data after that would undo half of it.
		boolean joinsLater = data != null && MovingBlocks.joinLater(state, data);
		level.setBlock(pos, state, Block.UPDATE_CLIENTS | (joinsLater ? Block.UPDATE_SKIP_ON_PLACE : 0));
		BlockEntity entity = data == null ? null : level.getBlockEntity(pos);
		if (entity != null) {
			load(entity, data);
			entity.setChanged();
		}
	}

	/** Gives the block here its contents back. */
	void load(BlockPos pos, CompoundTag data) {
		BlockEntity entity = level.getBlockEntity(pos);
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

	/** What was lifted off since this was last asked. */
	List<Loose> newlyLifted() {
		List<Loose> lifted = List.copyOf(loose.subList(reported, loose.size()));
		reported = loose.size();
		return lifted;
	}

	/**
	 * Puts everything that was lifted off onto the outside of the new terrain. What finds no place drops as an item.
	 *
	 * @param moves gets where everything went
	 */
	void putBackLoose(LongList terrain, LongSet occupied, List<GrabMovesPayload.Move> moves) {
		newTick();
		RandomSource random = level.getRandom();
		for (Loose thing : loose) {
			boolean done = false;
			for (int i = 0; i < PLACE_TRIES && !done && !terrain.isEmpty(); i++) {
				BlockPos on = BlockPos.of(terrain.getLong(random.nextInt(terrain.size())));
				for (Direction direction : SIDES) {
					if (putOn(on.relative(direction), thing, occupied)) {
						moves.add(new GrabMovesPayload.Move(thing.id(), thing.from(), on.relative(direction), thing.state()));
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
		reported = 0;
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
				return true;
			}
		}
		return false;
	}

	/** Drops blocks that found no place at all. */
	void drop(List<Taken> blocks, BlockPos at) {
		blocks.forEach(block -> drop(new Loose(block.id(), block.state(), block.data(), at)));
	}

	void drop(int id, BlockState state, @Nullable CompoundTag data, BlockPos at) {
		drop(new Loose(id, state, data, at));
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

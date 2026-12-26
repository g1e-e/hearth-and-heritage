package dev.g1ee.hearthandheritage.timefreeze;

import com.mojang.logging.LogUtils;
import dev.g1ee.hearthandheritage.network.SwappedPayload;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Trades everything inside a box for everything at another place: blocks with their data, entities, and
 * whatever {@link FreezeSupport} adds. Nothing is turned, only moved by whole blocks. Where the two places
 * overlap, what the box holds ends up where it was aimed at, and the rest fills the space it left.
 */
public final class BoxSwap {
	private static final Logger LOGGER = LogUtils.getLogger();
	/** Only tells the clients: nothing drops, pops off or reacts while half of it is still missing. */
	private static final int QUIETLY = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;

	private final ServerLevel level;
	private final ServerPlayer player;
	private final FreezeBox box;
	private final Vec3i offset;
	/** Every place whose block moves. */
	private final List<BlockPos> places = new ArrayList<>();
	/** Whether some block in one of the two places has to stay. */
	private boolean someStay;
	private final List<SwappedPayload.Structure> structures = new ArrayList<>();
	/** Where blocks from moving structures ended up. */
	private final LongSet added = new LongOpenHashSet();
	private @Nullable SwappedPayload news;

	/** Blocks that came out of moving structures, and where they land. */
	private final List<Lifted> loose = new ArrayList<>();

	private record Lifted(BlockPos to, BlockState state, @Nullable CompoundTag data) {
	}

	/** A block taken out of a moving structure, by where it was in there. */
	public record Loose(BlockPos pos, BlockState state, @Nullable CompoundTag data) {
	}

	public BoxSwap(ServerLevel level, ServerPlayer player, FreezeBox box, Vec3i offset) {
		this.level = level;
		this.player = player;
		this.box = box;
		this.offset = offset;
	}

	public ServerLevel level() {
		return level;
	}

	/** Around both places. */
	public AABB area() {
		return box.bounds().minmax(box.moved(offset).bounds());
	}

	/** Every place whose block moves. */
	public Iterable<BlockPos> places() {
		return places;
	}

	/** Where the block at this place goes, or null if it does not move. */
	public @Nullable BlockPos moved(BlockPos pos) {
		boolean inside = box.contains(pos);
		if (!inside && !box.contains(pos.subtract(offset)) || someStay && !isMovable(pos)) {
			return null;
		}
		// Whatever cannot be moved is skipped, and what was meant to go there takes the next place.
		BlockPos to = next(pos, inside);
		while (someStay && !isMovable(to)) {
			to = next(to, box.contains(to));
		}
		return to.equals(pos) ? null : to;
	}

	/** Where a block goes if every block can be moved. Always a permutation: every block moved makes room for another. */
	private BlockPos next(BlockPos from, boolean inside) {
		if (inside) {
			return from.offset(offset);
		}
		BlockPos to = from.subtract(offset);
		for (BlockPos before = to.subtract(offset); box.contains(before); before = before.subtract(offset)) {
			to = before;
		}
		return to;
	}

	/** Tells the clients that a structure of another mod is somewhere else all at once. */
	public void jumped(UUID structure, Vec3i step) {
		structures.add(new SwappedPayload.Structure(structure, new BlockPos(step)));
	}

	/** What to tell the clients, once they have the blocks. */
	public @Nullable SwappedPayload news() {
		return news;
	}

	/** Swaps the two places. Call {@link #settle} once time goes on again. */
	public void run() {
		if (offset.equals(Vec3i.ZERO)) {
			return;
		}
		boolean stoodFree = level.noCollision(player);
		findPlaces();
		TimeFreeze.SUPPORT.forEach(support -> support.prepare(this));
		List<Entity> entities = entities();
		List<Vec3i> steps = entities.stream().map(this::step).toList();
		moveBlocks();
		HeldTime.move(level, List.of(box.bounds(), box.moved(offset).bounds()), this::moved);
		for (int i = 0; i < entities.size(); i++) {
			move(entities.get(i), steps.get(i));
		}
		List<SwappedPayload.Moved> jumps = new ArrayList<>();
		for (int i = 0; i < entities.size(); i++) {
			if (!entities.get(i).isRemoved()) {
				jumps.add(new SwappedPayload.Moved(entities.get(i).getId(), entities.get(i).position(), new BlockPos(steps.get(i))));
			}
		}
		TimeFreeze.SUPPORT.forEach(support -> support.afterSwap(this));
		news = new SwappedPayload(box, new BlockPos(offset), jumps, List.copyOf(structures));
		loose.forEach(this::putDown);
		if (stoodFree) {
			makeRoomForPlayer();
		}
	}

	// --- blocks -----------------------------------------------------------------------------------

	/** Every block moves, bedrock and portals too. Only places outside the world or where the player may not build stay. */
	private boolean isMovable(BlockPos pos) {
		return level.isInWorldBounds(pos) && level.isLoaded(pos) && level.mayInteract(player, pos);
	}

	private void findPlaces() {
		AABB bounds = box.bounds();
		for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(bounds.minX), Mth.floor(bounds.minY), Mth.floor(bounds.minZ),
				Mth.floor(bounds.maxX), Mth.floor(bounds.maxY), Mth.floor(bounds.maxZ))) {
			if (box.contains(pos)) {
				BlockPos there = pos.offset(offset);
				places.add(pos.immutable());
				// Where the two places overlap, it comes up as part of the first.
				if (!box.contains(there)) {
					places.add(there);
				}
			}
		}
		someStay = !places.stream().allMatch(this::isMovable);
		if (someStay) {
			places.removeIf(place -> moved(place) == null);
		}
	}

	private void moveBlocks() {
		List<Lifted> lifted = new ArrayList<>();
		Map<BlockEntity, CompoundTag> blockEntities = new LinkedHashMap<>();
		for (BlockPos from : places) {
			BlockState state = level.getBlockState(from);
			BlockEntity entity = state.hasBlockEntity() ? level.getBlockEntity(from) : null;
			CompoundTag data = null;
			if (entity != null) {
				data = entity.saveWithFullMetadata(level.registryAccess());
				repoint(data);
				blockEntities.put(entity, data);
			}
			lifted.add(new Lifted(moved(from), state, data));
		}
		blockEntities.forEach((entity, data) -> TimeFreeze.SUPPORT.forEach(support -> support.beforeLift(entity, data)));
		blockEntities.keySet().forEach(entity -> level.removeBlockEntity(entity.getBlockPos()));
		for (Lifted block : lifted) {
			level.setBlock(block.to, block.state, QUIETLY);
		}
		for (Lifted block : lifted) {
			load(block);
		}
	}

	private void load(Lifted block) {
		if (block.data == null) {
			return;
		}
		BlockEntity entity = level.getBlockEntity(block.to);
		if (entity == null) {
			// What a piston is pushing does not come with its data by itself.
			entity = BlockEntity.loadStatic(block.to, block.state, block.data, level.registryAccess());
			if (entity != null) {
				level.setBlockEntity(entity);
			}
			return;
		}
		try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(entity.problemPath(), LOGGER)) {
			entity.loadWithComponents(TagValueInput.create(reporter, level.registryAccess(), block.data));
		}
		entity.setChanged();
		level.sendBlockUpdated(block.to, block.state, block.state, Block.UPDATE_CLIENTS);
	}

	/** Takes a block out of the level, with its data, without anything around it noticing. */
	public Loose take(BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		BlockEntity entity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
		CompoundTag data = entity == null ? null : entity.saveWithFullMetadata(level.registryAccess());
		if (entity != null) {
			TimeFreeze.SUPPORT.forEach(support -> support.beforeLift(entity, data));
			level.removeBlockEntity(pos);
		}
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), QUIETLY);
		return new Loose(pos.immutable(), state, data);
	}

	/**
	 * Puts blocks that were taken out of a moving structure down where the swap takes them. They were not on
	 * the grid, so they are turned to the closest right angle, and shifted together by less than a block.
	 *
	 * @param toWorld from places in the structure to places in the world, before the swap
	 */
	public void put(Collection<Loose> blocks, UnaryOperator<Vec3> toWorld) {
		GridTurn turn = GridTurn.closest(toWorld);
		Map<Vec3i, List<Loose>> together = new LinkedHashMap<>();
		blocks.forEach(block -> together.computeIfAbsent(step(toWorld.apply(Vec3.atCenterOf(block.pos))), step -> new ArrayList<>()).add(block));
		together.forEach((step, group) -> {
			Vec3 middle = group.stream().map(block -> Vec3.atCenterOf(block.pos)).reduce(Vec3.ZERO, Vec3::add).scale(1.0 / group.size());
			Vec3 to = toWorld.apply(middle).add(step.getX(), step.getY(), step.getZ());
			for (Loose block : group) {
				Vec3 at = to.add(turn.apply(Vec3.atCenterOf(block.pos).subtract(middle))).add(1.0E-4, 1.0E-4, 1.0E-4);
				loose.add(new Lifted(BlockPos.containing(at), turn.apply(block.state), block.data));
			}
		});
	}

	/** At the closest place that is free. */
	private void putDown(Lifted block) {
		BlockPos to = BlockPos.findClosestMatch(block.to, 4, 4, pos -> level.isInWorldBounds(pos) && level.isLoaded(pos) && level.getBlockState(pos).canBeReplaced()
				&& level.getFluidState(pos).isEmpty()).orElse(null);
		if (to == null) {
			BlockEntity holder = block.data == null ? null : BlockEntity.loadStatic(block.to, block.state, block.data, level.registryAccess());
			Block.dropResources(block.state, level, block.to, holder);
			return;
		}
		to = to.immutable();
		level.setBlock(to, block.state, QUIETLY);
		load(new Lifted(to, block.state, block.data));
		added.add(to.asLong());
	}

	/**
	 * Block entities that know the place of another block (a flower a bee found, the main block of a tank)
	 * should still find it. This looks for the ways places are saved, so it covers other mods too.
	 */
	private void repoint(CompoundTag data) {
		for (String key : List.copyOf(data.keySet())) {
			Tag to = repointed(data.get(key));
			if (to != null) {
				data.put(key, to);
			}
		}
		if (data.contains("X") && data.contains("Y") && data.contains("Z")) {
			BlockPos to = moved(new BlockPos(data.getIntOr("X", 0), data.getIntOr("Y", 0), data.getIntOr("Z", 0)));
			if (to != null) {
				data.putInt("X", to.getX());
				data.putInt("Y", to.getY());
				data.putInt("Z", to.getZ());
			}
		}
	}

	private @Nullable Tag repointed(@Nullable Tag tag) {
		switch (tag) {
			case CompoundTag compound -> repoint(compound);
			case ListTag list -> {
				for (int i = 0; i < list.size(); i++) {
					Tag to = repointed(list.get(i));
					if (to != null) {
						list.set(i, to);
					}
				}
			}
			case IntArrayTag ints when ints.getAsIntArray().length == 3 -> {
				int[] at = ints.getAsIntArray();
				BlockPos to = moved(new BlockPos(at[0], at[1], at[2]));
				return to == null ? null : new IntArrayTag(new int[]{to.getX(), to.getY(), to.getZ()});
			}
			case null, default -> {
			}
		}
		return null;
	}

	// --- entities ---------------------------------------------------------------------------------

	private static Vec3 middle(Entity entity) {
		return entity.getBoundingBox().getCenter();
	}

	/** Everything with its middle in one of the two places. The player who does this never moves. */
	private List<Entity> entities() {
		List<Entity> found = new ArrayList<>();
		AABB area = box.bounds().minmax(box.moved(offset).bounds()).inflate(2.0);
		for (Entity entity : level.getEntities((Entity) null, area, e -> !e.isPassenger())) {
			if (entity != player && !entity.hasIndirectPassenger(player) && !step(entity).equals(Vec3i.ZERO)) {
				found.add(entity);
			}
		}
		return found;
	}

	private Vec3i step(Entity entity) {
		Boolean goes = null;
		for (FreezeSupport support : TimeFreeze.SUPPORT) {
			goes = goes == null ? support.goesAlong(entity) : goes;
		}
		if (Boolean.FALSE.equals(goes)) {
			return Vec3i.ZERO;
		}
		Vec3i step = step(middle(entity));
		return Boolean.TRUE.equals(goes) && step.equals(Vec3i.ZERO) ? offset : step;
	}

	public Vec3i step(Vec3 at) {
		return step(box, offset, at);
	}

	/** How far something without a place on the grid moves when a box is swapped. */
	public static Vec3i step(FreezeBox box, Vec3i offset, Vec3 at) {
		if (box.contains(at)) {
			return offset;
		}
		if (!box.moved(offset).contains(at)) {
			return Vec3i.ZERO;
		}
		// Like the blocks around it, see next().
		Vec3i step = offset.multiply(-1);
		while (box.contains(at.add(step.getX() - offset.getX(), step.getY() - offset.getY(), step.getZ() - offset.getZ()))) {
			step = step.subtract(offset);
		}
		return step;
	}

	private void move(Entity entity, Vec3i step) {
		if (entity.isRemoved()) {
			return;
		}
		TimeFreeze.SUPPORT.forEach(support -> support.beforeMove(entity, step));
		Vec3 motion = entity.getDeltaMovement();
		Vec3 to = entity.position().add(step.getX(), step.getY(), step.getZ());
		if (entity instanceof ServerPlayer other) {
			other.connection.teleport(to.x, to.y, to.z, other.getYRot(), other.getXRot());
		} else {
			entity.teleportTo(to.x, to.y, to.z);
			entity.setDeltaMovement(motion);
		}
	}

	/** The destination always stays clear of the player's eyes, but it can cut into where their feet are. */
	private void makeRoomForPlayer() {
		for (int up = 0; up <= 2 * Mth.ceil(box.bounds().getYsize()); up++) {
			if (level.noCollision(player, player.getBoundingBox().move(0.0, up * 0.5, 0.0))) {
				if (up > 0) {
					player.teleportTo(player.getX(), player.getY() + up * 0.5, player.getZ());
				}
				return;
			}
		}
	}

	// --- afterwards -------------------------------------------------------------------------------

	/** Lets blocks along the edges notice their new neighbours: water flows, sand falls, torches without a wall drop. */
	public void settle() {
		LongSet edges = new LongOpenHashSet(added);
		added.forEach(pos -> Direction.stream().forEach(direction -> edges.add(BlockPos.of(pos).relative(direction).asLong())));
		// Deeper inside than this, a block goes together with all six around it. Where the places overlap, only the first is that simple.
		FreezeBox deep = box.shrunk(1.0);
		FreezeBox deepThere = box.intersects(box.moved(offset).bounds()) ? null : deep.moved(offset);
		for (BlockPos from : places) {
			if (!someStay && (deep.contains(from) || deepThere != null && deepThere.contains(from))) {
				continue;
			}
			BlockPos to = moved(from);
			for (Direction direction : Direction.values()) {
				BlockPos neighbor = to.relative(direction);
				// Still next to what it was next to before: nothing to notice.
				if (!neighbor.equals(moved(from.relative(direction)))) {
					edges.add(to.asLong());
					edges.add(neighbor.asLong());
				}
			}
		}
		for (long packed : edges) {
			BlockPos pos = BlockPos.of(packed);
			if (!level.isLoaded(pos)) {
				continue;
			}
			BlockState state = level.getBlockState(pos);
			if (state.isAir()) {
				continue;
			}
			Block.updateOrDestroy(state, Block.updateFromNeighbourShapes(state, level, pos), level, pos, Block.UPDATE_ALL);
			FluidState fluid = level.getFluidState(pos);
			if (!fluid.isEmpty()) {
				level.scheduleTick(pos, fluid.getType(), fluid.getType().getTickDelay(level));
			}
			level.neighborChanged(pos, state.getBlock(), null);
		}
	}
}

package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Shared right-click-hold line ability (creaking heart, beacon), parameterized by the block
 * it places, its damage per block moved and the sound played at each placed block.
 * <p>
 * On press the start distance d is the distance from the client's real camera to where its ray hits a
 * block within block interaction range, else the interaction range; the start point is camera + look * d,
 * and the start cell is the hit block itself (replaced), else the cell at the start point.
 * While held, every tick v += {@link #SPEED_STEP} (blocks per tick, v starts at 0), d += v, and the
 * current point is the CURRENT camera + CURRENT look * d (locked to the camera), placing temporary
 * blocks along the voxel line (any block but bedrock/barrier, {@link #maxBlocks} per activation) and damaging
 * living entities within {@link #HIT_RADIUS} of the moved segment once per activation.
 * Placed blocks revert after {@link #LINE_DECAY_TICKS} (also on chunk unload and server stop).
 */
final class ArtificeLineAbility {
	/** Ticks a right-click line's temporary blocks stay before reverting (20 ticks). */
	static final int LINE_DECAY_TICKS = 20;
	/** Ticks a beacon defensive pillar's temporary blocks stay before reverting. */
	static final int PILLAR_DECAY_TICKS = 10;
	static final double SPEED_STEP = 0.2;
	static final double HIT_RADIUS = 0.4;
	/** At most this many temporary blocks per server tick from each source (one line activation, or one pillar). */
	static final int MAX_PLACEMENTS_PER_TICK = 2;
	/** Sampling step for the voxel line (well below one block, so no cell is skipped in practice). */
	private static final double LINE_SAMPLE = 0.05;
	/** Ends an activation whose client stopped sending hold updates (lost STOP / connection hiccup). */
	private static final int HOLD_TIMEOUT_TICKS = 10;
	/** Place and restore without neighbor/shape updates, so nothing next to them pops or drops. */
	private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
	/** Placing over a block entity: also skip its removal side effects (no container contents spill). */
	private static final int PLACE_FLAGS = FLAGS | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;

	private static final Map<UUID, Run> RUNS = new HashMap<>();
	private static final Map<Key, Temp> TEMPS = new HashMap<>();

	private final Block block;
	private final float damagePerBlock;
	/** Played at each placed block, audible to nearby players. */
	private final SoundEvent placeSound;
	/** Most temporary blocks per activation of this line. */
	private final int maxBlocks;

	ArtificeLineAbility(Block block, float damagePerBlock, SoundEvent placeSound, int maxBlocks) {
		this.block = block;
		this.damagePerBlock = damagePerBlock;
		this.placeSound = placeSound;
		this.maxBlocks = maxBlocks;
	}

	private record Key(ResourceKey<Level> dimension, BlockPos pos) {
	}

	/** {@code blockEntity}: the replaced block entity's full NBT (with id and components), or null. */
	private record Temp(ServerLevel level, BlockState original, @Nullable CompoundTag blockEntity, BlockState placed, long expire) {
	}

	private static final class Run {
		final ArtificeLineAbility ability;
		final ServerLevel level;
		final Set<BlockPos> visited = new HashSet<>();
		final Set<UUID> hit = new HashSet<>();
		Vec3 point;
		Vec3 eye;
		Vec3 look;
		/** Distance from the camera to the point. */
		double distance;
		/** Blocks per tick. */
		double speed;
		int placed;
		long lastHold;
		/** Due cells not placed yet because of the per-tick limit (FIFO). */
		final ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		/** Reserved slots: placed + queued. */
		int reserved;
		/** Stopped moving (10 slots reserved, or left loaded chunks); stays while the queue drains. */
		boolean finished;
		long budgetTick = -1;
		int placedThisTick;

		Run(ArtificeLineAbility ability, ServerLevel level, Vec3 point, Vec3 look, long now) {
			this.ability = ability;
			this.level = level;
			this.point = point;
			this.look = look;
			this.lastHold = now;
		}
	}

	// --- activation ---------------------------------------------------------------------------

	/** Right click pressed: a fresh line (fresh count and hit list) from the client's camera ray. */
	void start(ServerPlayer player, Vec3 clientEye, Vec3 clientLook) {
		ServerLevel level = (ServerLevel) player.level();
		Vec3 eye = ArtificeCamera.eye(player, clientEye);
		Vec3 look = ArtificeCamera.look(player, clientLook);
		double range = player.blockInteractionRange();
		Vec3 far = eye.add(look.scale(range));
		BlockHitResult hit = level.clip(new ClipContext(eye, far, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
		double d = hit.getType() == HitResult.Type.MISS ? range : eye.distanceTo(hit.getLocation());
		Vec3 start = eye.add(look.scale(d));
		// The start cell is the looked-at block itself (it gets replaced); nothing hit: the cell at range.
		BlockPos cell = hit.getType() == HitResult.Type.MISS ? BlockPos.containing(start) : hit.getBlockPos().immutable();
		Run run = new Run(this, level, start, look, player.level().getServer().getTickCount());
		run.eye = eye;
		run.distance = d;
		RUNS.put(player.getUUID(), run);
		run.visited.add(cell);
		offer(run, player, cell);
	}

	/** Right click still held: the current client camera position and look direction. */
	static void hold(ServerPlayer player, Vec3 clientEye, Vec3 clientLook) {
		Run run = RUNS.get(player.getUUID());
		if (run != null) {
			run.eye = ArtificeCamera.eye(player, clientEye);
			run.look = ArtificeCamera.look(player, clientLook);
			run.lastHold = player.level().getServer().getTickCount();
		}
	}

	static void stop(ServerPlayer player) {
		RUNS.remove(player.getUUID());
	}

	/** Ends the player's activation if it belongs to this ability (item deselected, Artifice off). */
	void stopIfOwn(ServerPlayer player) {
		Run run = RUNS.get(player.getUUID());
		if (run != null && run.ability == this) {
			RUNS.remove(player.getUUID());
		}
	}

	// --- ticking ------------------------------------------------------------------------------

	static void tick(MinecraftServer server) {
		long now = server.getTickCount();
		if (!RUNS.isEmpty()) {
			Iterator<Map.Entry<UUID, Run>> it = RUNS.entrySet().iterator();
			while (it.hasNext()) {
				Map.Entry<UUID, Run> entry = it.next();
				Run run = entry.getValue();
				ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
				if (player == null || !player.isAlive() || player.isSpectator() || player.level() != run.level
						|| now - run.lastHold > HOLD_TIMEOUT_TICKS || !step(run, player)) {
					it.remove();
				}
			}
		}
		if (!TEMPS.isEmpty()) {
			Iterator<Map.Entry<Key, Temp>> it = TEMPS.entrySet().iterator();
			while (it.hasNext()) {
				Map.Entry<Key, Temp> entry = it.next();
				if (entry.getValue().expire <= now) {
					it.remove();
					restore(entry.getKey().pos(), entry.getValue());
				}
			}
		}
	}

	/** Places queued cells, up to the per-tick limit, re-validating each one. */
	private static void drain(Run run, ServerPlayer player, long now) {
		while (!run.queue.isEmpty() && budget(run, now) > 0) {
			BlockPos cell = run.queue.poll();
			if (run.placed >= run.ability.maxBlocks || (player.getBoundingBox().intersects(new AABB(cell)))) {
				run.reserved--;
				continue;
			}
			if (placeTemp(run.level, player, cell, run.ability.block.defaultBlockState(), run.ability.placeSound, LINE_DECAY_TICKS)) {
				run.placed++;
				run.placedThisTick++;
			} else {
				run.reserved--;
			}
		}
	}

	private static int budget(Run run, long now) {
		if (run.budgetTick != now) {
			run.budgetTick = now;
			run.placedThisTick = 0;
		}
		return MAX_PLACEMENTS_PER_TICK - run.placedThisTick;
	}

	/** A due cell: placed now if this tick's limit allows and nothing older waits, else queued. */
	private static void offer(Run run, ServerPlayer player, BlockPos pos) {
		if (run.reserved >= run.ability.maxBlocks) {
			return;
		}
		if (!run.level.isLoaded(pos)) {
			run.finished = true;
			return;
		}
		long now = run.level.getServer().getTickCount();
		if (run.queue.isEmpty() && budget(run, now) > 0) {
			if (placeTemp(run.level, player, pos, run.ability.block.defaultBlockState(), run.ability.placeSound, LINE_DECAY_TICKS)) {
				run.placed++;
				run.placedThisTick++;
				run.reserved++;
			}
			return;
		}
		run.queue.add(pos.immutable());
		run.reserved++;
	}

	/** One tick of movement. Returns false when the activation is over (its queue is then dropped). */
	private static boolean step(Run run, ServerPlayer player) {
		long now = run.level.getServer().getTickCount();
		drain(run, player, now);
		if (run.finished) {
			return !run.queue.isEmpty();
		}
		if (run.reserved >= run.ability.maxBlocks) {
			run.finished = true;
			return !run.queue.isEmpty();
		}
		return run.ability.move(run, player) || !run.queue.isEmpty();
	}

	/** Movement and damage for this tick. Returns false when the line itself is over. */
	private boolean move(Run run, ServerPlayer player) {
		run.speed += SPEED_STEP;
		run.distance += run.speed;
		Vec3 from = run.point;
		Vec3 to = run.eye.add(run.look.scale(run.distance));
		double distance = from.distanceTo(to);
		run.point = to;
		int samples = Math.max(1, (int) Math.ceil(distance / LINE_SAMPLE));
		for (int i = 1; i <= samples && run.reserved < run.ability.maxBlocks && !run.finished; i++) {
			BlockPos cell = BlockPos.containing(from.lerp(to, (double) i / samples));
			if (run.visited.add(cell)) {
				offer(run, player, cell);
			}
		}
		this.damage(run, player, from, to, distance);
		if (run.reserved >= run.ability.maxBlocks || run.finished) {
			run.finished = true;
		}
		return !run.finished && run.level.isLoaded(BlockPos.containing(to));
	}

	/**
	 * Places one temporary block (any block except bedrock and barrier, including block entities, whose
	 * full NBT is kept and whose contents are cleared first so nothing spills; inside build height, not
	 * spawn-protected, not over another temporary block; no neighbour/shape updates, so other parts of a
	 * multiblock stay) that reverts after {@code decayTicks}, and plays {@code sound} at it. Shared by
	 * the line abilities and the beacon auto-block. Callers keep it out of the player's hitbox.
	 */
	static boolean placeTemp(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState placed, SoundEvent sound, int decayTicks) {
		if (level.isOutsideBuildHeight(pos) || !level.isLoaded(pos) || !level.mayInteract(player, pos)) {
			return false;
		}
		BlockPos key = pos.immutable();
		Key mapKey = new Key(level.dimension(), key);
		if (TEMPS.containsKey(mapKey)) {
			return false;
		}
		BlockState original = level.getBlockState(key);
		if (original.is(Blocks.BEDROCK) || original.is(Blocks.BARRIER) || original == placed) {
			return false;
		}
		BlockEntity blockEntity = level.getBlockEntity(key);
		CompoundTag saved = null;
		if (blockEntity != null) {
			saved = blockEntity.saveWithFullMetadata(level.registryAccess());
			if (blockEntity instanceof Clearable clearable) {
				clearable.clearContent();
			}
		}
		if (!level.setBlock(key, placed, PLACE_FLAGS)) {
			if (blockEntity != null && saved != null) {
				loadBlockEntity(level, blockEntity, saved);
			}
			return false;
		}
		TEMPS.put(mapKey, new Temp(level, original, saved, placed, level.getServer().getTickCount() + decayTicks));
		level.playSound(null, key.getX() + 0.5, key.getY() + 0.5, key.getZ() + 0.5, sound, SoundSource.BLOCKS, 1.0F, 1.0F);
		return true;
	}

	private static void loadBlockEntity(ServerLevel level, BlockEntity blockEntity, CompoundTag tag) {
		blockEntity.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
		blockEntity.setChanged();
	}

	// --- multiblocks --------------------------------------------------------------------------

	/**
	 * The position of the other part of a two-part block (double-block halves such as doors and tall
	 * plants, beds, extended pistons and their heads), or null.
	 */
	static @Nullable BlockPos partner(BlockState state, BlockPos pos) {
		if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
			return state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
		}
		if (state.hasProperty(BlockStateProperties.BED_PART) && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
			Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
			return state.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT ? pos.relative(facing) : pos.relative(facing.getOpposite());
		}
		if (state.getBlock() instanceof PistonBaseBlock && state.getValue(PistonBaseBlock.EXTENDED)) {
			return pos.relative(state.getValue(BlockStateProperties.FACING));
		}
		if (state.getBlock() instanceof PistonHeadBlock) {
			return pos.relative(state.getValue(BlockStateProperties.FACING).getOpposite());
		}
		return null;
	}

	/** Whether {@code partnerState} at {@code partnerPos} is still the other part of {@code state} at {@code pos}. */
	private static boolean partOf(BlockState state, BlockPos pos, BlockState partnerState, BlockPos partnerPos) {
		if (!pos.equals(partner(partnerState, partnerPos))) {
			return false;
		}
		if (partnerState.is(state.getBlock())) {
			return true;
		}
		// Piston base and head: different blocks, same facing.
		boolean pistonPair = (state.getBlock() instanceof PistonBaseBlock && partnerState.getBlock() instanceof PistonHeadBlock)
				|| (state.getBlock() instanceof PistonHeadBlock && partnerState.getBlock() instanceof PistonBaseBlock);
		return pistonPair && state.getValue(BlockStateProperties.FACING) == partnerState.getValue(BlockStateProperties.FACING);
	}

	/** Every property of the surviving partner (same block) except the part/half property. */
	private static BlockState shared(BlockState partnerState, BlockState saved) {
		BlockState result = saved;
		for (Property<?> property : saved.getProperties()) {
			if (property == BlockStateProperties.DOUBLE_BLOCK_HALF || property == BlockStateProperties.BED_PART
					|| !partnerState.hasProperty(property)) {
				continue;
			}
			result = copy(result, partnerState, property);
		}
		return result;
	}

	private static <T extends Comparable<T>> BlockState copy(BlockState into, BlockState from, Property<T> property) {
		return into.setValue(property, from.getValue(property));
	}

	/**
	 * BlockStateMixin: a temporary block never changes its neighbours' shapes (e.g. the surviving half
	 * of a door whose other half is replaced keeps its state instead of breaking).
	 */
	static boolean suppressShapeUpdate(LevelReader level, BlockPos neighbourPos) {
		// ServerLevel first: worldgen and client threads never touch the map.
		return level instanceof ServerLevel serverLevel && !TEMPS.isEmpty() && isTemporary(serverLevel, neighbourPos);
	}

	/** BlockStateMixin: the upper half of a double block survives while its lower half is a temporary block. */
	static boolean keepsSurviving(BlockState state, LevelReader level, BlockPos pos) {
		return level instanceof ServerLevel serverLevel && !TEMPS.isEmpty() && state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
				&& state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER && isTemporary(serverLevel, pos.below());
	}

	private void damage(Run run, ServerPlayer player, Vec3 from, Vec3 to, double length) {
		damageAlong(run.level, player, from, to, (float) (this.damagePerBlock * length), run.hit);
	}

	/**
	 * Hits every living entity (except {@code player}, dead ones and spectators) whose hitbox inflated by
	 * {@link #HIT_RADIUS} touches the segment {@code from}-{@code to} with {@code damage}, unless it is
	 * already in {@code hit}; hit entities are added to {@code hit} (once per activation).
	 */
	static void damageAlong(ServerLevel level, ServerPlayer player, Vec3 from, Vec3 to, float damage, Set<UUID> hit) {
		AABB area = new AABB(from, to).inflate(HIT_RADIUS + 0.5);
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, area,
				e -> e != player && e.isAlive() && !e.isSpectator() && !hit.contains(e.getUUID()))) {
			AABB box = entity.getBoundingBox().inflate(HIT_RADIUS);
			if (box.contains(from) || box.clip(from, to).isPresent()) {
				hit.add(entity.getUUID());
				entity.hurtServer(level, player.damageSources().playerAttack(player), damage);
			}
		}
	}

	// --- cleanup ------------------------------------------------------------------------------

	/**
	 * Reverts one temporary block (its entry is already gone from {@link #TEMPS}) to the saved state and
	 * block entity NBT. The part of a two-part block comes back matching the CURRENT state of its
	 * surviving partner (door open/hinge/powered, bed occupied, ...), with a full neighbour update so the
	 * pair resyncs; if the partner is gone meanwhile (broken, piston retracted), the part is not restored
	 * (air), so nothing is orphaned or duplicated. If the partner is also still replaced, the saved state
	 * comes back quietly and the partner's own revert resyncs the pair.
	 */
	private static void restore(BlockPos pos, Temp temp) {
		ServerLevel level = temp.level;
		if (!level.isLoaded(pos) || level.getBlockState(pos) != temp.placed) {
			return;
		}
		BlockState target = temp.original;
		CompoundTag blockEntity = temp.blockEntity;
		int flags = FLAGS;
		BlockPos partnerPos = partner(target, pos);
		if (partnerPos != null && level.isLoaded(partnerPos)) {
			BlockState partnerState = level.getBlockState(partnerPos);
			Temp partnerTemp = TEMPS.get(new Key(level.dimension(), partnerPos));
			if (partnerTemp != null && partnerState == partnerTemp.placed) {
				flags = FLAGS; // both parts replaced: the saved state now, the partner's revert resyncs
			} else if (partOf(target, pos, partnerState, partnerPos)) {
				if (partnerState.is(target.getBlock())) {
					target = shared(partnerState, target);
				}
				flags = Block.UPDATE_ALL;
			} else {
				target = Blocks.AIR.defaultBlockState();
				blockEntity = null;
			}
		}
		level.setBlock(pos, target, flags);
		if (blockEntity != null) {
			BlockEntity restored = level.getBlockEntity(pos);
			if (restored != null) {
				loadBlockEntity(level, restored, blockEntity);
				level.sendBlockUpdated(pos, target, target, Block.UPDATE_CLIENTS);
			}
		}
	}

	/** Whether this block is a temporary line block (players may not break it for drops). */
	static boolean isTemporary(Level level, BlockPos pos) {
		return !TEMPS.isEmpty() && TEMPS.containsKey(new Key(level.dimension(), pos));
	}

	/** Chunk leaving (status drop or unload): restore its temporary blocks before it can be saved. */
	static void onChunkGone(ServerLevel level, LevelChunk chunk) {
		if (TEMPS.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<Key, Temp>> it = TEMPS.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<Key, Temp> entry = it.next();
			Temp temp = entry.getValue();
			BlockPos pos = entry.getKey().pos();
			if (temp.level == level && (pos.getX() >> 4) == chunk.getPos().x() && (pos.getZ() >> 4) == chunk.getPos().z()) {
				it.remove();
				if (chunk.getBlockState(pos) == temp.placed) {
					// Chunk-level: the saved state and block entity as they were (the chunk is about to be saved).
					chunk.setBlockState(pos, temp.original, FLAGS);
					if (temp.blockEntity != null) {
						BlockEntity restored = chunk.getBlockEntity(pos);
						if (restored != null) {
							loadBlockEntity(level, restored, temp.blockEntity);
						}
					}
				}
			}
		}
	}

	/** Server stopping (before the final save): restore everything and forget all activations. */
	static void restoreAll() {
		RUNS.clear();
		while (!TEMPS.isEmpty()) {
			Iterator<Map.Entry<Key, Temp>> it = TEMPS.entrySet().iterator();
			Map.Entry<Key, Temp> entry = it.next();
			it.remove();
			restore(entry.getKey().pos(), entry.getValue());
		}
	}

	static void forget(ServerPlayer player) {
		RUNS.remove(player.getUUID());
	}
}

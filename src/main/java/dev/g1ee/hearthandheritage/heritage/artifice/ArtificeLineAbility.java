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
import net.minecraft.world.item.ItemStack;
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
 * Shared right-click-hold line ability, parameterized by a {@link Material} (what each block of the line
 * is and where it comes from), its damage per block moved and the most blocks per activation.
 * <p>
 * On press a collider ray (non-collidable blocks such as grass, flowers and vines are looked through)
 * from the client's real camera finds the block looked at within block interaction range. The line starts
 * where a manually placed block would go: the hit block's position moved one step along the hit face. If
 * no block is in range, it starts at the cell at the end of the interaction range, at the point camera +
 * look * range. The camera distance d to the start point is the distance to the hit point (or the range).
 * While held, every tick v += {@link #SPEED_STEP} (blocks per tick, v starts at 0), d += v, and the line
 * head tries to move to the CURRENT camera + CURRENT look * d (locked to the camera, but by at most
 * v + {@link #MAX_LAG} blocks per tick), placing blocks along the voxel path and damaging living entities
 * within {@link #HIT_RADIUS} of the moved segment once per activation.
 * <p>
 * The head never passes through collidable blocks (empty collision shape = treated like air, never an
 * obstacle). With destruction mode ({@link BeaconSettings}) on it breaks the obstacle and drops its
 * loot as if mined with the correct plain tool (unbreakable blocks, protected spawn and adventure mode excepted), then goes
 * on; otherwise, or when it cannot break it, it slides along the surface: each axis it would cross into
 * a collidable block is dropped from the motion and the others kept. When every axis is blocked the
 * line stops growing.
 */
final class ArtificeLineAbility {
	/** Ticks a right-click line's temporary blocks stay before reverting (20 ticks). */
	static final int LINE_DECAY_TICKS = 20;
	static final double SPEED_STEP = 0.2;
	static final double HIT_RADIUS = 0.4;
	/** At most this many blocks per server tick from each activation (FIFO queue for the rest). */
	static final int MAX_PLACEMENTS_PER_TICK = 2;
	/** The head lags at most this far (blocks per tick, on top of the speed) behind the camera target. */
	private static final double MAX_LAG = 1.0;
	/** The start point is moved this far out of the hit face, so it lies inside the start cell. */
	private static final double START_NUDGE = 0.001;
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

	/** What a line is made of. */
	interface Material {
		enum Result {
			/** A block was (or will be) placed in the cell. */
			PLACED,
			/** This cell got nothing (blocked, protected, ...); the line goes on. */
			SKIPPED,
			/** No material left: the line stops. */
			EXHAUSTED
		}

		/** Whether the player still has material for at least one more block. */
		boolean hasMore(ServerPlayer player);

		/** Places (or starts placing) one block of the line in {@code cell}, consuming material. */
		Result place(ServerLevel level, ServerPlayer player, BlockPos cell);
	}

	/** The classic material: copies of one block, temporary (reverting after {@link #LINE_DECAY_TICKS}). */
	private record TempMaterial(Block block, SoundEvent placeSound) implements Material {
		@Override
		public boolean hasMore(ServerPlayer player) {
			return true;
		}

		@Override
		public Result place(ServerLevel level, ServerPlayer player, BlockPos cell) {
			return placeTemp(level, player, cell, this.block.defaultBlockState(), this.placeSound, LINE_DECAY_TICKS) ? Result.PLACED : Result.SKIPPED;
		}
	}

	private final Material material;
	private final float damagePerBlock;
	/** Most blocks per activation of this line. */
	private final int maxBlocks;

	ArtificeLineAbility(Block block, float damagePerBlock, SoundEvent placeSound, int maxBlocks) {
		this(new TempMaterial(block, placeSound), damagePerBlock, maxBlocks);
	}

	ArtificeLineAbility(Material material, float damagePerBlock, int maxBlocks) {
		this.material = material;
		this.damagePerBlock = damagePerBlock;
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
		/** The clicked (target) block that this line started from, if any: never replaced by this line, even in destruction mode. */
		@Nullable BlockPos target;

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
		// Collider clip: blocks without a collision shape (grass, flowers, vines, ...) are looked through.
		BlockHitResult hit = level.clip(new ClipContext(eye, far, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
		double d;
		Vec3 start;
		BlockPos cell;
		@Nullable BlockPos target = null;
		if (hit.getType() == HitResult.Type.MISS) {
			// Nothing in range: the point at the end of the interaction range, in the cell that contains it.
			d = range;
			start = eye.add(look.scale(range));
			cell = BlockPos.containing(start);
		} else {
			// Where a manually placed block would go: the hit block's position moved along the hit face.
			Direction face = hit.getDirection();
			d = eye.distanceTo(hit.getLocation());
			start = hit.getLocation().add(face.getStepX() * START_NUDGE, face.getStepY() * START_NUDGE, face.getStepZ() * START_NUDGE);
			cell = hit.getBlockPos().relative(face);
			target = hit.getBlockPos().immutable();
		}
		Run run = new Run(this, level, start, look, player.level().getServer().getTickCount());
		run.eye = eye;
		run.distance = d;
		run.target = target;
		RUNS.put(player.getUUID(), run);
		if (enter(run, player, cell)) {
			run.visited.add(cell);
			offer(run, player, cell);
		} else {
			run.finished = true;
		}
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
			Material.Result result = run.ability.material.place(run.level, player, cell);
			if (result == Material.Result.PLACED) {
				run.placed++;
				run.placedThisTick++;
			} else {
				run.reserved--;
				if (result == Material.Result.EXHAUSTED) {
					exhaust(run);
					return;
				}
			}
		}
	}

	/** No material left: nothing queued can be placed, and the line stops growing. */
	private static void exhaust(Run run) {
		run.reserved -= run.queue.size();
		run.queue.clear();
		run.finished = true;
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
		long now = run.level.getServer().getTickCount();
		if (run.queue.isEmpty() && budget(run, now) > 0) {
			Material.Result result = run.ability.material.place(run.level, player, pos);
			if (result == Material.Result.PLACED) {
				run.placed++;
				run.placedThisTick++;
				run.reserved++;
			} else if (result == Material.Result.EXHAUSTED) {
				exhaust(run);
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
		if (!run.ability.material.hasMore(player)) {
			exhaust(run);
			return false;
		}
		return run.ability.move(run, player) || !run.queue.isEmpty();
	}

	// --- obstacles ----------------------------------------------------------------------------

	/**
	 * Whether the head may be in {@code cell} (placing there): true when it is free (empty collision
	 * shape, like air, or part of this line's own path) or when it was an obstacle that destruction mode
	 * just broke. False when it is an obstacle that stays, or the chunk is not loaded (which also ends
	 * the line).
	 */
	private static boolean enter(Run run, ServerPlayer player, BlockPos cell) {
		if (!run.level.isLoaded(cell)) {
			run.finished = true;
			return false;
		}
		if (run.visited.contains(cell) || !isObstacle(run.level, cell)) {
			return true;
		}
		if (cell.equals(run.target)) {
			return false; // the clicked block: a solid obstacle to slide along, never replaced by this line
		}
		// Destruction mode: the line passes through obstacles, which the line block replaces temporarily
		// when it lands (the original comes back when the line block returns). Nothing is broken.
		return run.ability.material == BeaconEffect.LINE.material && BeaconSettings.isDestruction(player)
				&& canTemporarilyReplace(run.level, player, cell);
	}

	/** A collidable block (non-empty collision shape) or a temporary line block. Grass, flowers, vines, air, fluids are not. */
	static boolean isObstacle(ServerLevel level, BlockPos cell) {
		if (isTemporary(level, cell)) {
			return true;
		}
		BlockState state = level.getBlockState(cell);
		return !state.isAir() && !state.getCollisionShape(level, cell).isEmpty();
	}

	/**
	 * Destruction mode: whether an obstacle {@code cell} may be replaced temporarily by a beacon line
	 * block. False (the line slides instead) for unbreakable blocks (hardness below 0, bedrock, barrier),
	 * blocks that are themselves temporary line blocks, spawn protection and adventure mode.
	 */
	static boolean canTemporarilyReplace(ServerLevel level, ServerPlayer player, BlockPos cell) {
		BlockState state = level.getBlockState(cell);
		return state.getDestroySpeed(level, cell) >= 0.0F && !state.is(Blocks.BEDROCK) && !state.is(Blocks.BARRIER)
				&& !isTemporary(level, cell) && !isPendingLineReturn(level, cell)
				&& level.mayInteract(player, cell) && !player.blockActionRestricted(level, cell, player.gameMode());
	}

	/** A beacon line block placed earlier that has not returned yet (its cell is reserved). */
	private static boolean isPendingLineReturn(ServerLevel level, BlockPos cell) {
		return BeaconServer.isPendingLineCell(level, cell);
	}

	/** The saved original of a temporarily replaced cell: its state and its block entity's full NBT (or null). */
	record SavedOriginal(BlockState state, @Nullable CompoundTag blockEntity) {
	}

	/**
	 * Saves what is in {@code pos} before a beacon line block replaces it (same logic as the temporary
	 * line blocks: full block entity NBT kept, container contents cleared first so nothing spills, no drops).
	 */
	static SavedOriginal saveOriginal(ServerLevel level, BlockPos pos) {
		BlockState original = level.getBlockState(pos);
		BlockEntity blockEntity = level.getBlockEntity(pos);
		CompoundTag saved = null;
		if (blockEntity != null) {
			saved = blockEntity.saveWithFullMetadata(level.registryAccess());
			if (blockEntity instanceof Clearable clearable) {
				clearable.clearContent();
			}
		}
		return new SavedOriginal(original, saved);
	}

	/**
	 * Puts back the saved original of a temporarily replaced cell after its line block left (see
	 * {@link #restore}). {@code stillReplaced} false means the line block is already gone and the cell is
	 * air or a fluid; then the original is put back only if nothing else occupies the cell.
	 */
	static void restoreOriginal(ServerLevel level, BlockPos pos, BlockState original, @Nullable CompoundTag blockEntity, BlockState placed) {
		restore(pos, new Temp(level, original, blockEntity, placed, 0L), true);
	}

	/** Movement and damage for this tick. Returns false when the line itself is over. */
	private boolean move(Run run, ServerPlayer player) {
		run.speed += SPEED_STEP;
		run.distance += run.speed;
		Vec3 from = run.point;
		Vec3 delta = run.eye.add(run.look.scale(run.distance)).subtract(from);
		double length = delta.length();
		double maxMove = run.speed + MAX_LAG;
		if (length > maxMove) {
			delta = delta.scale(maxMove / length);
			length = maxMove;
		}
		int samples = Math.max(1, (int) Math.ceil(length / LINE_SAMPLE));
		double[] step = {delta.x / samples, delta.y / samples, delta.z / samples};
		Vec3 current = from;
		BlockPos cell = BlockPos.containing(current);
		for (int i = 0; i < samples && run.reserved < run.ability.maxBlocks && !run.finished; i++) {
			boolean wanted = false;
			boolean moved = false;
			for (int axis = 0; axis < 3 && !run.finished; axis++) {
				if (Math.abs(step[axis]) < 1.0E-9) {
					continue;
				}
				wanted = true;
				Vec3 next = current.add(axis == 0 ? step[0] : 0.0, axis == 1 ? step[1] : 0.0, axis == 2 ? step[2] : 0.0);
				BlockPos nextCell = BlockPos.containing(next);
				if (nextCell.equals(cell)) {
					current = next;
					moved = true;
				} else if (run.visited.contains(nextCell)) {
					current = next;
					cell = nextCell;
					moved = true;
				} else if (enter(run, player, nextCell)) {
					current = next;
					cell = nextCell;
					moved = true;
					run.visited.add(nextCell);
					offer(run, player, nextCell);
				}
				// else: blocked on this axis: its motion is dropped, the others slide along the surface
			}
			if (wanted && !moved) {
				run.finished = true; // blocked on every axis: stops growing
			}
		}
		run.point = current;
		this.damage(run, player, from, current, from.distanceTo(current));
		if (run.reserved >= run.ability.maxBlocks || run.finished) {
			run.finished = true;
		}
		return !run.finished && run.level.isLoaded(BlockPos.containing(current));
	}

	/**
	 * Places one temporary block (any block except bedrock and barrier, including block entities, whose
	 * full NBT is kept and whose contents are cleared first so nothing spills; inside build height, not
	 * spawn-protected, not over another temporary block; no neighbour/shape updates, so other parts of a
	 * multiblock stay) that reverts after {@code decayTicks}, and plays {@code sound} at it. Used by
	 * the line abilities. Callers keep it out of the player's hitbox.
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
		restore(pos, temp, false);
	}

	private static void restore(BlockPos pos, Temp temp, boolean allowGone) {
		ServerLevel level = temp.level;
		if (!level.isLoaded(pos)) {
			return;
		}
		BlockState current = level.getBlockState(pos);
		if (allowGone) {
			// Line blocks: match by block, since connection states (bars, panes, fences, walls) change after placing.
			if (!current.is(temp.placed.getBlock()) && !(current.isAir() || current.canBeReplaced())) {
				return;
			}
		} else if (current != temp.placed) {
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

package dev.g1ee.hearthandheritage.heritage.artifice;

import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbitConfig;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbitMath;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbits;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.Magnetism;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.OrbitLoop;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.Orbiter;
import dev.g1ee.hearthandheritage.network.BeaconOrbitPayload;
import dev.g1ee.hearthandheritage.platform.Net;
import dev.g1ee.hearthandheritage.platform.PlayerData;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.sounds.SoundSource;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.LevelReader;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconLineReturns;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import dev.g1ee.hearthandheritage.network.BeaconConsumePayload;
import dev.g1ee.hearthandheritage.network.BeaconFlightPayload;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeLineAbility.Material;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Server side of the beacon: the per-player orbit store (saved with the player), orbit simulation,
 * orbiter damage and projectile blocking, the death drop, the return to the inventory when the beacon
 * leaves the Artifice hotbar, client sync, and the ammo API ({@link #takeOrbiter}).
 */
public final class BeaconServer {
	/** Saved with the player; not copied on death (orbiters drop when the player dies). */
	private static final PlayerData.Key<BeaconOrbits> ORBITS = PlayerData.persistent("lodestone_orbits", BeaconOrbits.CODEC, null, false);

	private static boolean initialized;

	private BeaconServer() {
	}

	static synchronized void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		Net.clientbound(BeaconOrbitPayload.TYPE, BeaconOrbitPayload.CODEC);
		Net.clientbound(BeaconFlightPayload.TYPE, BeaconFlightPayload.CODEC);
		Net.clientbound(BeaconConsumePayload.TYPE, BeaconConsumePayload.CODEC);
		Net.clientbound(dev.g1ee.hearthandheritage.network.BeaconTaskPayload.TYPE, dev.g1ee.hearthandheritage.network.BeaconTaskPayload.CODEC);
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
				!(entity instanceof ServerPlayer player) || !BeaconCombat.tryShield(player, source, amount));
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) ->
				BeaconCombat.onDamaged(entity, source, damageTaken));
		net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
			if (player instanceof ServerPlayer serverPlayer) {
				BeaconCombat.noteSwing(serverPlayer, entity);
			}
			return net.minecraft.world.InteractionResult.PASS;
		});
		net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
				BeaconCombat.clear(handler.getPlayer().getUUID()));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> BeaconCombat.clearAll());
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			// Blocks still in flight land now, so none is lost.
			for (Flight flight : new ArrayList<>(FLIGHTS)) {
				land(server, flight);
			}
			FLIGHTS.clear();
		});
		ServerLifecycleEvents.SERVER_STARTED.register(Magnetism::recompute);
		ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> Magnetism.recompute(server));
		ServerTickEvents.END_SERVER_TICK.register(BeaconServer::tick);
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer player) {
				BeaconCombat.clear(player.getUUID());
				dropAll(player);
			}
		});
		ServerPlayerEvents.JOIN.register(player -> {
			deliverLineReturns(player);
			syncAll(player);
		});
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> syncAll(newPlayer));
		ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> {
			BeaconCombat.clear(player.getUUID());
			syncAll(player);
		});
		EntityTrackingEvents.START_TRACKING.register((tracked, viewer) -> {
			if (tracked instanceof ServerPlayer owner) {
				BeaconOrbits orbits = orbits(owner);
				if (orbits != null && !orbits.isEmpty()) {
					send(viewer, owner, orbits);
				}
			}
		});
	}

	// ------------------------------------------------------------------------------------------
	// Store access and the ammo API
	// ------------------------------------------------------------------------------------------

	/** The player's orbit store, or null when they never had one. */
	public static @Nullable BeaconOrbits orbits(ServerPlayer player) {
		return ORBITS.get(player);
	}

	static BeaconOrbits orbitsOrCreate(ServerPlayer player) {
		BeaconOrbits orbits = ORBITS.get(player);
		if (orbits == null) {
			orbits = BeaconOrbits.create(player.getRandom(), player.level().getGameTime());
			ORBITS.set(player, orbits);
		}
		return orbits;
	}

	/**
	 * The player's orbit store, advanced to now, when their orbiters are active (beacon in the Artifice
	 * hotbar, orbiting enabled, alive, not spectating); otherwise null.
	 */
	static @Nullable BeaconOrbits activeOrbits(ServerPlayer player) {
		if (player instanceof FakePlayer || !player.isAlive() || player.isSpectator()) {
			return null;
		}
		BeaconOrbits orbits = orbits(player);
		if (orbits == null || orbits.isEmpty() || !ArtificeServer.vaultHolds(player, Items.BEACON)) {
			return null;
		}
		if (!(BeaconOrbitConfig.ORBIT_ACTIVE_WHEN_NOT_SELECTED || ArtificeServer.activeEffect(player, BeaconEffect.class))) {
			return null;
		}
		orbits.advanceTo(player.level().getGameTime());
		return orbits;
	}

	/** Every orbiter the player has right now (a snapshot list; the orbiters themselves are live). */
	public static List<Orbiter> orbiters(ServerPlayer player) {
		BeaconOrbits orbits = orbits(player);
		List<Orbiter> out = new ArrayList<>();
		if (orbits != null) {
			for (OrbitLoop loop : orbits.loops()) {
				out.addAll(loop.orbiters());
			}
		}
		return out;
	}

	/**
	 * Removes and returns a random orbiter (for abilities that launch orbiters as ammo), or null when
	 * the player has none. Synced to clients. The caller owns the returned orbiter.
	 */
	public static @Nullable Orbiter takeOrbiter(ServerPlayer player) {
		BeaconOrbits orbits = orbits(player);
		if (orbits == null) {
			return null;
		}
		// Prefer an orbiter that is in its slot; a busy one (out on a combat flight) is only used when
		// nothing else is left, and its flight simply ends.
		int[] at = pickRandom(player, orbits, false);
		Orbiter taken = at == null ? null : orbits.take(at[0], at[1]);
		if (taken != null) {
			BeaconCombat.forget(player, taken);
			changed(player, orbits);
		}
		return taken;
	}

	/** {loop, index} of a random orbiter (blocks only if {@code blocksOnly}, else any), free ones first; null if none. */
	private static int @Nullable [] pickRandom(ServerPlayer player, BeaconOrbits orbits, boolean blocksOnly) {
		long now = player.level().getGameTime();
		List<int[]> free = new ArrayList<>();
		List<int[]> all = new ArrayList<>();
		List<OrbitLoop> loops = orbits.loops();
		for (int l = 0; l < loops.size(); l++) {
			List<Orbiter> list = loops.get(l).orbiters();
			for (int i = 0; i < list.size(); i++) {
				if (blocksOnly && !list.get(i).isBlock()) {
					continue;
				}
				all.add(new int[] {l, i});
				if (BeaconCombat.isFree(player, list.get(i), now)) {
					free.add(new int[] {l, i});
				}
			}
		}
		List<int[]> pool = free.isEmpty() ? all : free;
		return pool.isEmpty() ? null : pool.get(player.getRandom().nextInt(pool.size()));
	}

	/** Removes and returns orbiter {@code index} of loop {@code loop}, or null. Synced to clients. */
	public static @Nullable Orbiter takeOrbiter(ServerPlayer player, int loop, int index) {
		BeaconOrbits orbits = orbits(player);
		Orbiter taken = orbits == null ? null : orbits.take(loop, index);
		if (taken != null) {
			BeaconCombat.forget(player, taken);
			changed(player, orbits);
		}
		return taken;
	}

	// ------------------------------------------------------------------------------------------
	// Ammunition: orbiting ITEMS pay for every Artifice consumable (blocks are reserved for the line)
	// ------------------------------------------------------------------------------------------

	/** The orbiter chosen to pay next, per player: what is shown (thrown item, arrow pickup) is what is consumed. */
	private static final java.util.Map<java.util.UUID, Orbiter> NEXT_ITEM = new java.util.HashMap<>();

	/** How many orbiting items (not blocks) the player has. */
	public static int itemOrbiterCount(ServerPlayer player) {
		int count = 0;
		for (Orbiter orbiter : orbiters(player)) {
			if (!orbiter.isBlock()) {
				count++;
			}
		}
		return count;
	}

	/**
	 * The item orbiter that will be consumed next (random among the player's item orbiters, then kept
	 * until it is taken or gone), without removing it; null when there is none.
	 */
	public static @Nullable Orbiter peekItemOrbiter(ServerPlayer player) {
		long now = player.level().getGameTime();
		Orbiter chosen = NEXT_ITEM.get(player.getUUID());
		if (chosen != null && locate(player, chosen) != null && BeaconCombat.isFree(player, chosen, now)) {
			return chosen;
		}
		NEXT_ITEM.remove(player.getUUID());
		// Free (in-slot) item orbiters first; busy ones only when no other item is left.
		List<Orbiter> items = new ArrayList<>();
		List<Orbiter> freeItems = new ArrayList<>();
		for (Orbiter orbiter : orbiters(player)) {
			if (!orbiter.isBlock()) {
				items.add(orbiter);
				if (BeaconCombat.isFree(player, orbiter, now)) {
					freeItems.add(orbiter);
				}
			}
		}
		if (!freeItems.isEmpty()) {
			items = freeItems;
		}
		if (items.isEmpty()) {
			return null;
		}
		chosen = items.get(player.getRandom().nextInt(items.size()));
		NEXT_ITEM.put(player.getUUID(), chosen);
		return chosen;
	}

	/**
	 * Ammo API, item-only variant of {@link #takeOrbiter}: removes and returns the item orbiter chosen by
	 * {@link #peekItemOrbiter} (a random one), or null when the player has no item orbiters. Synced to
	 * clients; unless disabled in the config the orbiter flies to the player's hand and vanishes.
	 */
	public static @Nullable Orbiter takeItemOrbiter(ServerPlayer player) {
		Orbiter chosen = peekItemOrbiter(player);
		if (chosen == null) {
			return null;
		}
		NEXT_ITEM.remove(player.getUUID());
		int[] at = locate(player, chosen);
		BeaconOrbits orbits = orbits(player);
		if (at == null || orbits == null) {
			return null;
		}
		orbits.advanceTo(player.level().getGameTime());
		Vec3 from = slotPos(player, orbits.loops().get(at[0]), at[0], at[1]);
		Orbiter taken = orbits.take(at[0], at[1]);
		if (taken == null) {
			return null;
		}
		BeaconCombat.forget(player, taken);
		changed(player, orbits);
		if (BeaconOrbitConfig.CONSUME_FLIGHT_TICKS > 0) {
			Vec3 hand = player.getEyePosition().add(player.getLookAngle().scale(0.6)).add(0.0, -0.3, 0.0);
			BeaconConsumePayload payload = new BeaconConsumePayload(taken.stack().copyWithCount(1), from, hand, BeaconOrbitConfig.CONSUME_FLIGHT_TICKS);
			java.util.Set<ServerPlayer> viewers = new java.util.HashSet<>(PlayerLookup.tracking(player));
			viewers.add(player);
			for (ServerPlayer viewer : viewers) {
				if (Net.canSend(viewer, BeaconConsumePayload.TYPE)) {
					Net.send(viewer, payload);
				}
			}
		}
		return taken;
	}

	/** {loop, index} of exactly this orbiter object, or null. */
	private static int @Nullable [] locate(ServerPlayer player, Orbiter orbiter) {
		BeaconOrbits orbits = orbits(player);
		if (orbits == null) {
			return null;
		}
		List<OrbitLoop> loops = orbits.loops();
		for (int l = 0; l < loops.size(); l++) {
			List<Orbiter> list = loops.get(l).orbiters();
			for (int i = 0; i < list.size(); i++) {
				if (list.get(i) == orbiter) {
					return new int[] {l, i};
				}
			}
		}
		return null;
	}

	/** Adds an orbiter to the closest loop with space. False when every loop is full (nothing changes). */
	static boolean addOrbiter(ServerPlayer player, Orbiter orbiter) {
		return addOrbiter(player, orbiter, null);
	}

	/** Adds an orbiter; with {@code entryFrom} it flies from there to its orbit slot on clients (visual only). */
	static boolean addOrbiter(ServerPlayer player, Orbiter orbiter, @Nullable Vec3 entryFrom) {
		BeaconOrbits orbits = orbitsOrCreate(player);
		orbits.advanceTo(player.level().getGameTime());
		if (!orbits.add(orbiter, player.getRandom())) {
			player.getInventory().placeItemBackInInventory(orbiter.stack().copy());
			return false;
		}
		orbits.markEntry(orbiter, entryFrom == null ? center(player) : entryFrom, player.level().getGameTime());
		changed(player, orbits);
		return true;
	}

	private static void changed(ServerPlayer player, BeaconOrbits orbits) {
		ORBITS.set(player, orbits); // re-set so the attachment is marked dirty
		syncAll(player);
	}

	// ------------------------------------------------------------------------------------------
	// Tick: simulation, removal check, damage, projectiles, resync
	// ------------------------------------------------------------------------------------------

	private static void tick(MinecraftServer server) {
		landDue(server);
		tickLineReturns(server);
		BeaconCombat.tick(server);
		boolean resync = server.getTickCount() % Math.max(1, BeaconOrbitConfig.RESYNC_INTERVAL_TICKS) == 0;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player instanceof FakePlayer) {
				continue;
			}
			BeaconOrbits orbits = orbits(player);
			if (orbits == null) {
				continue;
			}
			List<Orbiter> overflow = orbits.takeOverflow();
			if (!overflow.isEmpty()) {
				for (Orbiter orbiter : overflow) {
					player.getInventory().placeItemBackInInventory(orbiter.stack().copy());
				}
				changed(player, orbits);
			}
			if (orbits.isEmpty()) {
				continue;
			}
			// The beacon left the Artifice hotbar: every orbiter goes into the inventory (overflow drops at the feet).
			if (!ArtificeServer.vaultHolds(player, Items.BEACON)) {
				for (Orbiter orbiter : orbits.takeAll()) {
					player.getInventory().placeItemBackInInventory(orbiter.stack().copy());
				}
				changed(player, orbits);
				continue;
			}
			ServerLevel level = (ServerLevel) player.level();
			orbits.advanceTo(level.getGameTime());
			boolean effective = BeaconOrbitConfig.ORBIT_ACTIVE_WHEN_NOT_SELECTED || ArtificeServer.activeEffect(player, BeaconEffect.class);
			if (effective && player.isAlive() && !player.isSpectator()) {
				interact(level, player, orbits);
			}
			if (resync) {
				syncAll(player);
			}
		}
	}

	// ------------------------------------------------------------------------------------------
	// Block line: orbiting blocks fly to their place and land as real, permanent blocks
	// ------------------------------------------------------------------------------------------

	/** A block on its way from an orbit to {@code cell}. */
	private record Flight(ServerLevel level, java.util.UUID player, BlockPos cell, Orbiter orbiter, long arrive) {
	}

	private static final List<Flight> FLIGHTS = new ArrayList<>();

	/** How many orbiting blocks (not items) the player has. */
	static int blockOrbiterCount(ServerPlayer player) {
		int count = 0;
		for (Orbiter orbiter : orbiters(player)) {
			if (orbiter.isBlock()) {
				count++;
			}
		}
		return count;
	}

	/**
	 * The block line's material: takes a random orbiting BLOCK (items stay), sends it flying to {@code cell}
	 * and places it there on arrival. SKIPPED (nothing consumed) when the player may not build there,
	 * EXHAUSTED when no orbiting block is left.
	 */
	static Material.Result launchBlock(ServerLevel level, ServerPlayer player, BlockPos cell) {
		BeaconOrbits orbits = orbits(player);
		if (orbits == null) {
			return Material.Result.EXHAUSTED;
		}
		orbits.advanceTo(level.getGameTime());
		List<int[]> candidates = new ArrayList<>();
		List<OrbitLoop> loops = orbits.loops();
		for (int l = 0; l < loops.size(); l++) {
			List<Orbiter> list = loops.get(l).orbiters();
			for (int i = 0; i < list.size(); i++) {
				if (list.get(i).isBlock()) {
					candidates.add(new int[] {l, i});
				}
			}
		}
		if (candidates.isEmpty()) {
			return Material.Result.EXHAUSTED;
		}
		// Blocks that are in their slot first; a busy one (combat flight) only when no other block is left.
		List<int[]> freeCandidates = new ArrayList<>();
		for (int[] c : candidates) {
			if (BeaconCombat.isFree(player, loops.get(c[0]).orbiters().get(c[1]), level.getGameTime())) {
				freeCandidates.add(c);
			}
		}
		if (!freeCandidates.isEmpty()) {
			candidates = freeCandidates;
		}
		if (level.isOutsideBuildHeight(cell) || !level.mayInteract(player, cell) || player.blockActionRestricted(level, cell, player.gameMode())) {
			return Material.Result.SKIPPED;
		}
		int[] pick = candidates.get(player.getRandom().nextInt(candidates.size()));
		Vec3 from = slotPos(player, loops.get(pick[0]), pick[0], pick[1]);
		Orbiter orbiter = orbits.take(pick[0], pick[1]);
		if (orbiter == null || orbiter.block() == null) {
			return Material.Result.SKIPPED;
		}
		BeaconCombat.forget(player, orbiter);
		changed(player, orbits);
		FLIGHTS.add(new Flight(level, player.getUUID(), cell.immutable(), orbiter, level.getGameTime() + BeaconOrbitConfig.LINE_FLIGHT_TICKS));
		BeaconFlightPayload payload = new BeaconFlightPayload(orbiter.block(), from, cell, BeaconOrbitConfig.LINE_FLIGHT_TICKS);
		java.util.Set<ServerPlayer> viewers = new java.util.HashSet<>(PlayerLookup.tracking(level, cell));
		viewers.addAll(PlayerLookup.tracking(player));
		viewers.add(player);
		for (ServerPlayer viewer : viewers) {
			if (Net.canSend(viewer, BeaconFlightPayload.TYPE)) {
				Net.send(viewer, payload);
			}
		}
		return Material.Result.PLACED;
	}

	private static void landDue(MinecraftServer server) {
		if (FLIGHTS.isEmpty()) {
			return;
		}
		List<Flight> due = new ArrayList<>();
		FLIGHTS.removeIf(flight -> {
			if (flight.level().getGameTime() >= flight.arrive()) {
				due.add(flight);
				return true;
			}
			return false;
		});
		for (Flight flight : due) {
			land(server, flight);
		}
	}

	/** Places the block for good, or gives it back (orbit, else inventory, else a dropped item) if it cannot go there any more. */
	private static final int QUIET_PLACE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	/** A cell a line block wants: whether it may go there, and whether it temporarily replaces an obstacle. */
	private record CellCheck(boolean ok, boolean replace) {
	}

	private static CellCheck checkCell(ServerLevel level, @Nullable ServerPlayer owner, BlockPos cell) {
		if (!level.isLoaded(cell) || level.isOutsideBuildHeight(cell)) {
			return new CellCheck(false, false);
		}
		boolean obstacle = ArtificeLineAbility.isObstacle(level, cell);
		boolean replace = obstacle && owner != null && BeaconSettings.isDestruction(owner)
				&& ArtificeLineAbility.canTemporarilyReplace(level, owner, cell);
		boolean ok = (!obstacle || replace) && !isPendingLineCell(level, cell)
				&& (owner == null || (level.mayInteract(owner, cell) && !owner.blockActionRestricted(level, cell, owner.gameMode())
						&& !owner.getBoundingBox().intersects(new AABB(cell))));
		return new CellCheck(ok, replace);
	}

	/** The other cell of a multi-part block (door half, bed part) for {@code state} at {@code cell}, or null. */
	private static @Nullable BlockPos otherPart(BlockState state, BlockPos cell) {
		if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
			return state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? cell.above() : cell.below();
		}
		if (state.hasProperty(BlockStateProperties.BED_PART) && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
			Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
			return state.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT ? cell.relative(facing) : cell.relative(facing.getOpposite());
		}
		return null;
	}

	/** The state of the other part: same block, other half/part, otherwise matching this state. */
	private static BlockState otherPartState(BlockState state) {
		if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
			return state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF,
					state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? DoubleBlockHalf.UPPER : DoubleBlockHalf.LOWER);
		}
		return state.setValue(BlockStateProperties.BED_PART,
				state.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT ? BedPart.HEAD : BedPart.FOOT);
	}

	private static void land(MinecraftServer server, Flight flight) {
		ServerLevel level = flight.level();
		BlockPos cell = flight.cell();
		BlockState state = flight.orbiter().block();
		ServerPlayer owner = server.getPlayerList().getPlayer(flight.player());
		CellCheck main = checkCell(level, owner, cell);
		boolean ok = state != null && main.ok();
		// Multi-part blocks place every part. Fallback: if the other part cannot go anywhere, nothing is
		// placed and the block goes back to the orbit (a lone half would be broken or look wrong).
		BlockPos other = state == null ? null : otherPart(state, cell);
		CellCheck otherCheck = other == null ? null : checkCell(level, owner, other);
		if (other != null && !otherCheck.ok()) {
			ok = false;
		}
		boolean replace = main.replace();
		BlockState original = level.getBlockState(cell);
		ArtificeLineAbility.SavedOriginal saved = ok && replace ? ArtificeLineAbility.saveOriginal(level, cell) : null;
		boolean otherReplace = other != null && otherCheck.replace();
		BlockState otherOriginal = other == null ? null : level.getBlockState(other);
		ArtificeLineAbility.SavedOriginal otherSaved = ok && otherReplace ? ArtificeLineAbility.saveOriginal(level, other) : null;
		// Record the pending return before placing, so the line block is protected from support and shape
		// updates from the moment it appears.
		BeaconLineReturns.Pending pending = null;
		if (ok && (BeaconOrbitConfig.LINE_BLOCK_RETURN_TICKS > 0 || replace || otherReplace)) {
			BeaconLineReturns data = BeaconLineReturns.get(server);
			long expire = server.overworld().getGameTime() + Math.max(1, BeaconOrbitConfig.LINE_BLOCK_RETURN_TICKS);
			java.util.Optional<BeaconLineReturns.Part> part = java.util.Optional.empty();
			if (other != null) {
				part = java.util.Optional.of(new BeaconLineReturns.Part(other.immutable(), otherPartState(state), otherOriginal, otherReplace,
						otherReplace ? java.util.Optional.of(otherSaved.state()) : java.util.Optional.empty(),
						otherReplace ? java.util.Optional.ofNullable(otherSaved.blockEntity()) : java.util.Optional.empty()));
			}
			pending = new BeaconLineReturns.Pending(flight.player(), level.dimension(), cell.immutable(),
					state, original, expire, replace,
					replace ? java.util.Optional.of(saved.state()) : java.util.Optional.empty(),
					replace ? java.util.Optional.ofNullable(saved.blockEntity()) : java.util.Optional.empty(), part);
			data.pending().add(pending);
			data.setDirty();
		}
		if (ok && level.setBlock(cell, state, replace || other != null ? QUIET_PLACE : Block.UPDATE_ALL)) {
			if (other != null) {
				level.setBlock(other, otherPartState(state), QUIET_PLACE);
			}
			// Let neighbours connect to the new block(s) (bars, panes, fences), now that they are protected.
			level.updateNeighborsAt(cell, state.getBlock());
			if (other != null) {
				level.updateNeighborsAt(other, state.getBlock());
			}
			SoundType sound = state.getSoundType();
			level.playSound(null, cell, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
			level.gameEvent(owner, GameEvent.BLOCK_PLACE, cell);
			return;
		}
		if (pending != null) {
			BeaconLineReturns.get(server).pending().remove(pending);
		}
		if (saved != null && level.isLoaded(cell) && level.getBlockState(cell) == original) {
			// Placement failed: put the saved block entity data back.
			ArtificeLineAbility.restoreOriginal(level, cell, saved.state(), saved.blockEntity(), original);
		}
		if (otherSaved != null && level.isLoaded(other)) {
			ArtificeLineAbility.restoreOriginal(level, other, otherSaved.state(), otherSaved.blockEntity(), level.getBlockState(other));
		}
		if (owner != null) {
			addOrbiter(owner, flight.orbiter());
		} else if (level.isLoaded(cell)) {
			Block.popResource(level, cell, flight.orbiter().stack().copy());
		}
	}

	/** Whether a beacon line block that has not returned yet sits in {@code cell} (either part). */
	static boolean isPendingLineCell(ServerLevel level, BlockPos cell) {
		return pendingAt(level, cell) != null;
	}

	private static BeaconLineReturns.@Nullable Pending pendingAt(ServerLevel level, BlockPos cell) {
		for (BeaconLineReturns.Pending p : BeaconLineReturns.get(level.getServer()).pending()) {
			if (p.dimension() != level.dimension()) {
				continue;
			}
			if (p.pos().equals(cell) || (p.part().isPresent() && p.part().get().pos().equals(cell))) {
				return p;
			}
		}
		return null;
	}

	/** A line block is still in its cell if the cell holds the same block (connection states may have changed). */
	private static boolean lineBlockThere(BlockState current, BlockState placed) {
		return current.is(placed.getBlock());
	}

	/**
	 * Mixin hook: line blocks placed by the beacon line stay put without support and are not removed by
	 * shape updates. True if {@code pos} is a pending line cell holding its line block.
	 */
	public static boolean keepsLineBlock(LevelReader level, BlockPos pos) {
		if (!(level instanceof ServerLevel serverLevel) || BeaconLineReturns.get(serverLevel.getServer()).pending().isEmpty()) {
			return false;
		}
		BeaconLineReturns.Pending p = pendingAt(serverLevel, pos);
		if (p == null) {
			return false;
		}
		BlockState placed = p.part().isPresent() && p.part().get().pos().equals(pos) ? p.part().get().placed() : p.placed();
		return serverLevel.getBlockState(pos).is(placed.getBlock());
	}

	/**
	 * Mixin hook after a scheduled tick or a neighbour change of a line block: if the block removed itself
	 * (lost support, broke off), put it back with the state it had.
	 */
	public static void afterLineBlockUpdate(net.minecraft.world.level.Level level, BlockPos pos, BlockState before) {
		if (level instanceof ServerLevel serverLevel && !serverLevel.getBlockState(pos).is(before.getBlock()) && keepsLineBlock(serverLevel, pos, before)) {
			serverLevel.setBlock(pos, before, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		}
	}

	private static boolean keepsLineBlock(ServerLevel serverLevel, BlockPos pos, BlockState before) {
		if (BeaconLineReturns.get(serverLevel.getServer()).pending().isEmpty()) {
			return false;
		}
		BeaconLineReturns.Pending p = pendingAt(serverLevel, pos);
		if (p == null) {
			return false;
		}
		BlockState placed = p.part().isPresent() && p.part().get().pos().equals(pos) ? p.part().get().placed() : p.placed();
		return before.is(placed.getBlock());
	}

	/** Restores one cell of a returned line block: the saved original if it was a temporary replacement. */
	private static void clearLineCell(ServerLevel level, BlockPos pos, BlockState placed, BlockState original, boolean temporary,
			java.util.Optional<BlockState> replaced, java.util.Optional<CompoundTag> replacedNbt) {
		BlockState current = level.getBlockState(pos);
		boolean there = lineBlockThere(current, placed);
		if (temporary && replaced.isPresent()) {
			if (there || current.isAir() || current.canBeReplaced()) {
				if (there) {
					spillLineBlock(level, pos);
				}
				ArtificeLineAbility.restoreOriginal(level, pos, replaced.get(), replacedNbt.orElse(null), placed);
			}
		} else if (there) {
			BlockState restore = original.getFluidState().isEmpty() ? Blocks.AIR.defaultBlockState() : original.getFluidState().createLegacyBlock();
			level.setBlock(pos, restore, Block.UPDATE_ALL);
		}
	}

	// ------------------------------------------------------------------------------------------
	// Line blocks return to their owner's orbit after LINE_BLOCK_RETURN_TICKS
	// ------------------------------------------------------------------------------------------

	private static void tickLineReturns(MinecraftServer server) {
		BeaconLineReturns data = BeaconLineReturns.get(server);
		if (data.pending().isEmpty()) {
			return;
		}
		long now = server.overworld().getGameTime();
		Iterator<BeaconLineReturns.Pending> it = data.pending().iterator();
		boolean dirty = false;
		while (it.hasNext()) {
			BeaconLineReturns.Pending p = it.next();
			ServerLevel level = server.getLevel(p.dimension());
			if (level == null) {
				it.remove();
				dirty = true;
				continue;
			}
			boolean loaded = level.isLoaded(p.pos()) && (p.part().isEmpty() || level.isLoaded(p.part().get().pos()));
			if (!loaded) {
				continue; // wait until the chunk is loaded, so the block can be checked and removed
			}
			BlockState current = level.getBlockState(p.pos());
			boolean stillThere = lineBlockThere(current, p.placed());
			boolean partThere = p.part().isEmpty() || lineBlockThere(level.getBlockState(p.part().get().pos()), p.part().get().placed());
			if (p.expire() > now) {
				// Picked up manually or broken before the return: if any part is gone, the rest goes back too
				// and temporarily replaced originals come back now.
				if (stillThere && partThere) {
					continue;
				}
				it.remove();
				dirty = true;
				restoreCells(level, p, stillThere, partThere);
				if (stillThere || partThere) {
					giveBackLineBlock(server, data, level, p);
				}
				continue;
			}
			it.remove();
			dirty = true;
			restoreCells(level, p, stillThere, partThere);
			if (!stillThere && !partThere) {
				continue; // picked up, broken or replaced: skip
			}
			SoundType sound = p.placed().getSoundType();
			level.playSound(null, p.pos(), sound.getBreakSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
			giveBackLineBlock(server, data, level, p);
		}
		if (dirty) {
			data.setDirty();
		}
	}

	/** Removes the line block's parts that are still there and restores originals under them. */
	private static void restoreCells(ServerLevel level, BeaconLineReturns.Pending p, boolean stillThere, boolean partThere) {
		clearLineCell(level, p.pos(), p.placed(), p.original(), p.temporary(), p.replaced(), p.replacedNbt());
		if (p.part().isPresent()) {
			BeaconLineReturns.Part part = p.part().get();
			clearLineCell(level, part.pos(), part.placed(), part.original(), part.temporary(), part.replaced(), part.replacedNbt());
		}
	}

	private static void giveBackLineBlock(MinecraftServer server, BeaconLineReturns data, ServerLevel level, BeaconLineReturns.Pending p) {
		ItemStack stack = new ItemStack(p.placed().getBlock());
		if (stack.isEmpty()) {
			return;
		}
		ServerPlayer owner = server.getPlayerList().getPlayer(p.owner());
		if (owner != null) {
			giveReturnedBlock(owner, stack, p.placed(), owner.level() == level ? Vec3.atCenterOf(p.pos()) : null);
		} else {
			data.deliveries().add(new BeaconLineReturns.Delivery(p.owner(), stack, p.placed()));
		}
	}

	/** Clears a line block's container contents before it is removed, so nothing spills from it. */
	private static void spillLineBlock(ServerLevel level, BlockPos pos) {
		if (level.getBlockEntity(pos) instanceof net.minecraft.world.Clearable clearable) {
			clearable.clearContent();
		}
	}

	/** Puts a returned block into the owner's orbit (closest loop with space), else the inventory (overflow dropped). */
	private static void giveReturnedBlock(ServerPlayer owner, ItemStack stack, BlockState state, @Nullable Vec3 from) {
		Orbiter orbiter = new Orbiter(stack.copy(), state);
		if (ArtificeServer.vaultHolds(owner, Items.BEACON) && addOrbiter(owner, orbiter, from)) {
			return;
		}
		owner.getInventory().placeItemBackInInventory(stack.copy());
	}

	/** Hands blocks that returned while the owner was offline to them when they join. */
	private static void deliverLineReturns(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		BeaconLineReturns data = BeaconLineReturns.get(server);
		boolean dirty = data.deliveries().removeIf(d -> {
			if (!d.owner().equals(player.getUUID())) {
				return false;
			}
			giveReturnedBlock(player, d.stack(), d.state(), null);
			return true;
		});
		if (dirty) {
			data.setDirty();
		}
	}

	/** The player's chest (entry/ammo flights start here; shield, projectile and counterattack geometry is measured from it). */
	static Vec3 center(ServerPlayer player) {
		return player.position().add(0.0, player.getBbHeight() * BeaconOrbitConfig.CHEST_HEIGHT_FRACTION, 0.0);
	}

	/** The torso transform approximated from vanilla pose logic (player space, origin at the feet). */
	static org.joml.Matrix4f torso(ServerPlayer player) {
		return BeaconOrbitMath.serverTorso(player, player.yBodyRot, 1.0F);
	}

	/** The ring centre of ring {@code l}: the torso transform applied to the fixed torso-local offset. */
	static Vec3 ringCenter(ServerPlayer player, int l) {
		return player.position().add(BeaconOrbitMath.torsoPoint(torso(player), BeaconOrbitMath.torsoLocalCenter(l)));
	}

	/** The base ring centre (no per-ring forward offset), for search boxes. */
	static Vec3 ringCenter(ServerPlayer player) {
		return ringCenter(player, -1);
	}

	/** World position of orbiter {@code index} of ring {@code l} (the loop must be advanced to now). */
	static Vec3 slotPos(ServerPlayer player, OrbitLoop loop, int l, int index) {
		double tilt = BeaconOrbitMath.ringTilt(BeaconOrbitMath.torsoPitch(player, 1.0F) + BeaconOrbitMath.torsoBend(player));
		return ringCenter(player, l).add(BeaconOrbitMath.toWorld(loop.offset(l, index), player.yBodyRot, tilt));
	}

	private record Placed(Orbiter orbiter, Vec3 pos) {
	}

	private static void interact(ServerLevel level, ServerPlayer player, BeaconOrbits orbits) {
		Vec3 center = ringCenter(player);
		List<Placed> placed = new ArrayList<>();
		List<OrbitLoop> loops = orbits.loops();
		for (int l = 0; l < loops.size(); l++) {
			OrbitLoop loop = loops.get(l);
			List<Orbiter> list = loop.orbiters();
			for (int i = 0; i < list.size(); i++) {
				if (!BeaconCombat.isBusy(player, list.get(i))) {
					placed.add(new Placed(list.get(i), slotPos(player, loop, l, i)));
				}
			}
		}
		if (placed.isEmpty()) {
			return;
		}
		double reach = BeaconOrbitMath.maxReach();
		AABB area = new AABB(center, center).inflate(reach);
		long now = level.getGameTime();

		// Damage living things (not the owner) touching an orbiter (off by default).
		DamageSource source = player.damageSources().playerAttack(player);
		for (LivingEntity target : !BeaconOrbitConfig.PASSIVE_CONTACT_DAMAGE ? List.<LivingEntity>of()
				: level.getEntitiesOfClass(LivingEntity.class, area, e -> e != player && e.isAlive() && !e.isSpectator())) {
			for (Placed p : placed) {
				if (!target.isAlive()) {
					break;
				}
				if (target.getBoundingBox().inflate(p.orbiter().hitRadius()).contains(p.pos()) && p.orbiter().tryCooldown(target.getId(), now)) {
					BeaconCombat.orbiterHurt(level, target, source, BeaconOrbitConfig.ORBITER_DAMAGE);
				}
			}
		}

		// Destroy projectiles that are not the player's own: where they moved this tick and where they move next tick.
		if (!BeaconOrbitConfig.BLOCK_PROJECTILES) {
			return;
		}
		AABB search = area.inflate(BeaconOrbitConfig.PROJECTILE_SEARCH_EXTRA);
		for (Projectile projectile : level.getEntitiesOfClass(Projectile.class, search, e -> !e.isRemoved())) {
			if (projectile.getOwner() == player) {
				continue;
			}
			Vec3 previous = new Vec3(projectile.xo, projectile.yo, projectile.zo);
			Vec3 now3 = projectile.position();
			Vec3 next = now3.add(projectile.getDeltaMovement());
			double size = projectile.getBbWidth() / 2.0;
			for (Placed p : placed) {
				double radius = p.orbiter().hitRadius() + BeaconOrbitConfig.PROJECTILE_MARGIN + size;
				double r2 = radius * radius;
				if (segmentDistanceSqr(previous, now3, p.pos()) <= r2 || segmentDistanceSqr(now3, next, p.pos()) <= r2) {
					projectile.discard();
					break;
				}
			}
		}
	}

	/** Squared distance from point {@code p} to the segment {@code a}-{@code b}. */
	static double segmentDistanceSqr(Vec3 a, Vec3 b, Vec3 p) {
		Vec3 ab = b.subtract(a);
		double len2 = ab.lengthSqr();
		if (len2 < 1.0E-12) {
			return a.distanceToSqr(p);
		}
		double t = Math.max(0.0, Math.min(1.0, p.subtract(a).dot(ab) / len2));
		return a.add(ab.scale(t)).distanceToSqr(p);
	}

	// ------------------------------------------------------------------------------------------
	// Death drop
	// ------------------------------------------------------------------------------------------

	private static void dropAll(ServerPlayer player) {
		BeaconOrbits orbits = orbits(player);
		if (orbits == null || orbits.isEmpty()) {
			return;
		}
		for (Orbiter orbiter : orbits.takeAll()) {
			player.drop(orbiter.stack().copy(), true, false);
		}
		changed(player, orbits);
	}

	// ------------------------------------------------------------------------------------------
	// Sync
	// ------------------------------------------------------------------------------------------

	/** Sends the player's orbit state to them and to everyone tracking them. */
	static void syncAll(ServerPlayer player) {
		BeaconOrbits orbits = orbits(player);
		BeaconOrbits snapshot = orbits == null ? BeaconOrbits.empty() : orbits;
		send(player, player, snapshot);
		for (ServerPlayer viewer : PlayerLookup.tracking(player)) {
			if (viewer != player) {
				send(viewer, player, snapshot);
			}
		}
	}

	private static void send(ServerPlayer viewer, ServerPlayer owner, BeaconOrbits orbits) {
		if (Net.canSend(viewer, BeaconOrbitPayload.TYPE)) {
			Net.send(viewer, new BeaconOrbitPayload(owner.getId(), orbits));
		}
	}
}

package dev.g1ee.hearthandheritage.heritage.artifice;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import dev.g1ee.hearthandheritage.network.ArtificeEffectPayload;
import dev.g1ee.hearthandheritage.network.CompassSelectionPayload;
import dev.g1ee.hearthandheritage.platform.Net;
import dev.g1ee.hearthandheritage.platform.PlayerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Recovery compass in the Artifice vault (selected, Artifice toggled on): swap places between two
 * spots, bringing one selected block (or multiblock) or entity along, or move that selection to where
 * you look without going anywhere.
 * <ul>
 *   <li>Left click with nothing selected: select what is looked at (entity or block, within creative
 *       interaction range). Unbreakable blocks and portals are refused. Never breaks or attacks.</li>
 *   <li>Left click on the selection itself: deselect.</li>
 *   <li>Left click with a selection while looking at anything else: move the selection to the look
 *       target (block hit, or the point at max range) with the same forced placement as a right click,
 *       swaps and multiblocks included. The player does not move; {@code pos} and {@code posLook} do not
 *       change. The selection is cleared afterwards.</li>
 *   <li>Right click with nothing saved: save {@code pos} (where the player stands) and
 *       {@code posLook} (what they look at). No teleport.</li>
 *   <li>Right click otherwise: remember the current spot and look, move the selection to
 *       {@code posLook}, teleport the player to {@code pos}, then store the remembered spot and look as
 *       the new {@code pos} and {@code posLook} and clear the selection.</li>
 *   <li>The selection is also cleared when a move fails, when the selected Artifice slot is no longer
 *       the compass, and when Artifice is toggled off ({@link #onInactive}).</li>
 * </ul>
 */
final class RecoveryCompassEffect implements ArtificeItemEffect {
	/** Creative block interaction range: 4.5 base + 0.5 creative modifier. */
	static final double BLOCK_RANGE = 5.0;
	/** Creative entity interaction range: 3.0 base + 2.0 creative modifier. */
	static final double ENTITY_RANGE = 5.0;
	/** Minimum game ticks between two accepted right clicks from the network (packet spam guard). */
	static final int USE_COOLDOWN_TICKS = 4;

	private static final PlayerData.Key<CompassState> STATE = PlayerData.persistent("artifice_compass", CompassState.CODEC, CompassState::new);

	static CompassState state(ServerPlayer player) {
		return STATE.getOrCreate(player);
	}

	private static void saveState(ServerPlayer player, CompassState state) {
		STATE.set(player, state);
	}

	// ------------------------------------------------------------------------------------------
	// Left click: select / deselect
	// ------------------------------------------------------------------------------------------

	@Override
	public void onAttack(ServerPlayer player, ArtificeLook look) {
		ServerLevel level = (ServerLevel) player.level();
		CompassState state = state(player);
		HitResult hit = pick(player, look);

		if (state.hasSelection()) {
			// Looking at the selection itself deselects; looking at anything else moves it there.
			if (lookingAtSelection(level, state, hit)) {
				state.clearSelection();
			} else {
				moveSelection(player, state, lookTarget(player, look));
			}
			saveState(player, state);
			sync(player);
			return;
		}

		if (hit instanceof EntityHitResult entityHit) {
			Entity target = entityHit.getEntity();
			if (target instanceof EnderDragonPart part) {
				target = part.parentMob;
			}
			state.selectEntity(target.getUUID());
		} else if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
			BlockPos pos = blockHit.getBlockPos();
			if (!CompassStructures.structureImmovable(level, pos)) {
				state.selectBlock(GlobalPos.of(level.dimension(), pos.immutable()));
			}
		}
		saveState(player, state);
		sync(player);
	}

	/** True if the click hit the current selection (any part of a multiblock). */
	private static boolean lookingAtSelection(ServerLevel level, CompassState state, @Nullable HitResult hit) {
		if (hit instanceof EntityHitResult entityHit) {
			Entity target = entityHit.getEntity();
			if (target instanceof EnderDragonPart part) {
				target = part.parentMob;
			}
			return target.getUUID().equals(state.selectedEntity);
		}
		if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
			GlobalPos selected = state.selectedBlock;
			BlockPos pos = blockHit.getBlockPos();
			return selected != null && selected.dimension() == level.dimension() && CompassStructures.cells(level, pos).contains(selected.pos());
		}
		return false;
	}

	/**
	 * Moves the current selection (block or entity) to {@code target}, always clearing the selection
	 * afterwards, whether it worked or not. Shared by the right click (the player teleports as well)
	 * and the left click move.
	 */
	private static void moveSelection(ServerPlayer player, CompassState state, CompassState.SavedLook target) {
		MinecraftServer server = player.level().getServer();
		ServerLevel targetLevel = server.getLevel(target.dimension());
		if (state.selectedBlock != null) {
			ServerLevel sourceLevel = server.getLevel(state.selectedBlock.dimension());
			if (sourceLevel != null && targetLevel != null) {
				BlockPos origin = state.selectedBlock.pos();
				CompassBlockMover.Outcome outcome = CompassBlockMover.move(player, sourceLevel, origin, targetLevel, target);
				if (outcome.result() == CompassBlockMover.Result.MOVED) {
					playTeleportSound(sourceLevel, Vec3.atCenterOf(origin));
					playTeleportSound(targetLevel, Vec3.atCenterOf(CompassBlockMover.targetCell(targetLevel, player, target)));
				}
			}
		} else if (state.selectedEntity != null) {
			Entity entity = findEntity(server, state.selectedEntity);
			if (entity != null && entity.isAlive() && targetLevel != null) {
				ServerLevel originLevel = (ServerLevel) entity.level();
				Vec3 origin = entity.position();
				Entity moved = moveEntity(entity, targetLevel, target);
				if (moved != null) {
					playTeleportSound(originLevel, origin);
					playTeleportSound(targetLevel, moved.position());
				}
			}
		}
		state.clearSelection();
	}

	// ------------------------------------------------------------------------------------------
	// Right click: save, or teleport + move + swap
	// ------------------------------------------------------------------------------------------

	@Override
	public void onUse(ServerPlayer player, ArtificeLook look) {
		CompassState state = state(player);
		if (state.cooldownTicks > 0) {
			return; // death-save cooldown: no setting markers, no teleport
		}
		MinecraftServer server = player.level().getServer();
		ServerLevel here = (ServerLevel) player.level();

		CompassState.SavedPos tmpPos = new CompassState.SavedPos(here.dimension(), player.position(), look.yRot(), look.xRot());
		CompassState.SavedLook tmpPosLook = lookTarget(player, look);

		ServerLevel destination = state.pos == null ? null : server.getLevel(state.pos.dimension());
		if (state.pos == null || state.posLook == null || destination == null) {
			state.pos = tmpPos;
			state.posLook = tmpPosLook;
			saveState(player, state);
			return;
		}
		CompassState.SavedPos pos = state.pos;
		CompassState.SavedLook posLook = state.posLook;

		// Move the selection first (forced placement, swaps), then the player; the selection is cleared
		// either way.
		moveSelection(player, state, posLook);
		teleport(player, destination, pos);

		state.pos = tmpPos;
		state.posLook = tmpPosLook;
		saveState(player, state);
		sync(player);
	}

	/** Called for players whose selected Artifice stack is not the compass (or Artifice is off): drop any selection. */
	@Override
	public void onInactive(ServerPlayer player) {
		CompassState state = STATE.get(player);
		if (state != null && state.hasSelection()) {
			state.clearSelection();
			saveState(player, state);
			sync(player);
		}
	}

	@Override
	public void onJoin(ServerPlayer player) {
		sync(player);
	}

	// ------------------------------------------------------------------------------------------
	// Targeting: the client's crosshair result when the client sent one, else a server-side raycast
	// ------------------------------------------------------------------------------------------

	/**
	 * Extra distance allowed when validating the client's crosshair result against the server's eye
	 * position: covers the eye/camera offset a height or scale mod can introduce, plus latency.
	 */
	static final double CLIENT_HIT_MARGIN = 3.0;

	private static Vec3 viewVector(ArtificeLook look) {
		return Vec3.directionFromRotation(look.xRot(), look.yRot());
	}

	private static double blockRange(ServerPlayer player) {
		return player.blockInteractionRange();
	}

	private static double entityRange(ServerPlayer player) {
		return player.entityInteractionRange();
	}

	private static BlockHitResult clipBlocks(ServerPlayer player, ArtificeLook look, double range) {
		Vec3 eye = player.getEyePosition();
		Vec3 end = eye.add(viewVector(look).scale(range));
		return player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
	}

	/**
	 * The client's crosshair result, rebuilt on the server, if the client sent one and it is sane:
	 * finite coordinates, within the player's live interaction range plus {@link #CLIENT_HIT_MARGIN}
	 * of the server's eye position, a block hit whose point lies on its block, and an entity hit whose
	 * entity exists in the player's level. Null means "no usable client result": raycast on the server.
	 */
	private static @Nullable HitResult clientHit(ServerPlayer player, ArtificeLook look) {
		ArtificeEffectPayload.ClientHit hit = look.clientHit();
		if (hit == null || !hit.present()) {
			return null;
		}
		Vec3 location = hit.location();
		if (!Double.isFinite(location.x) || !Double.isFinite(location.y) || !Double.isFinite(location.z)) {
			return null;
		}
		Vec3 eye = player.getEyePosition();
		double allowed = Math.max(blockRange(player), entityRange(player)) + CLIENT_HIT_MARGIN;
		if (eye.distanceToSqr(location) > allowed * allowed) {
			return null;
		}
		ServerLevel level = (ServerLevel) player.level();
		switch (hit.kind()) {
			case ArtificeEffectPayload.ClientHit.ENTITY -> {
				Entity entity = level.getEntity(hit.entityId());
				if (entity == null || entity == player || !entity.isPickable()) {
					return null;
				}
				return new EntityHitResult(entity, location);
			}
			case ArtificeEffectPayload.ClientHit.BLOCK -> {
				if (!new AABB(hit.blockPos()).inflate(1.0E-3).contains(location)) {
					return null;
				}
				return new BlockHitResult(location, hit.face(), hit.blockPos(), false);
			}
			case ArtificeEffectPayload.ClientHit.MISS -> {
				return BlockHitResult.miss(location, hit.face(), hit.blockPos());
			}
			default -> {
				return null;
			}
		}
	}

	/**
	 * The block under the crosshair within block interaction range (the client's crosshair result when it
	 * is sane, else a server raycast), or null when the crosshair is on an entity or nothing. Used by the
	 * beacon.
	 */
	static @Nullable BlockHitResult lookedAtBlock(ServerPlayer player, ArtificeLook look) {
		HitResult client = clientHit(player, look);
		if (client != null) {
			return client instanceof BlockHitResult blockHit && client.getType() == HitResult.Type.BLOCK ? blockHit : null;
		}
		BlockHitResult hit = clipBlocks(player, look, blockRange(player));
		return hit.getType() == HitResult.Type.BLOCK ? hit : null;
	}

	/** What a left click selects: the nearer of the looked-at entity and block, like vanilla picking. */
	static @Nullable HitResult pick(ServerPlayer player, ArtificeLook look) {
		HitResult client = clientHit(player, look);
		if (client != null) {
			return client.getType() == HitResult.Type.MISS ? null : client;
		}
		Vec3 eye = player.getEyePosition();
		Vec3 view = viewVector(look);
		double blockRange = blockRange(player);
		double entityRange = entityRange(player);
		BlockHitResult block = clipBlocks(player, look, blockRange);
		double blockDistSqr = block.getType() == HitResult.Type.BLOCK ? eye.distanceToSqr(block.getLocation()) : Double.MAX_VALUE;

		Vec3 end = eye.add(view.scale(entityRange));
		AABB search = player.getBoundingBox().expandTowards(view.scale(entityRange)).inflate(1.0);
		double maxSqr = Math.min(entityRange * entityRange, blockDistSqr);
		EntityHitResult entity = ProjectileUtil.getEntityHitResult(player, eye, end, search,
				e -> !e.isSpectator() && e.isPickable(), maxSqr);
		if (entity != null && eye.distanceToSqr(entity.getLocation()) <= maxSqr) {
			return entity;
		}
		return block.getType() == HitResult.Type.BLOCK ? block : null;
	}

	/**
	 * The look target saved as {@code posLook}: the block hit within range, or, if nothing is hit, the
	 * point at max range (its cell, with the face pointing back at the player). An entity under the
	 * crosshair is a point target at the hit spot, like a miss.
	 */
	static CompassState.SavedLook lookTarget(ServerPlayer player, ArtificeLook look) {
		HitResult client = clientHit(player, look);
		if (client != null) {
			if (client instanceof BlockHitResult blockHit && client.getType() == HitResult.Type.BLOCK) {
				return new CompassState.SavedLook(player.level().dimension(), blockHit.getBlockPos().immutable(), blockHit.getDirection(),
						blockHit.getLocation(), false, look.yRot(), look.xRot());
			}
			Vec3 point = client.getLocation();
			Direction towardPlayer = Direction.getApproximateNearest(viewVector(look)).getOpposite();
			return new CompassState.SavedLook(player.level().dimension(), BlockPos.containing(point), towardPlayer,
					point, true, look.yRot(), look.xRot());
		}
		double blockRange = blockRange(player);
		BlockHitResult hit = clipBlocks(player, look, blockRange);
		if (hit.getType() == HitResult.Type.BLOCK) {
			return new CompassState.SavedLook(player.level().dimension(), hit.getBlockPos().immutable(), hit.getDirection(),
					hit.getLocation(), false, look.yRot(), look.xRot());
		}
		Vec3 view = viewVector(look);
		Vec3 point = player.getEyePosition().add(view.scale(blockRange));
		Direction towardPlayer = Direction.getApproximateNearest(view).getOpposite();
		return new CompassState.SavedLook(player.level().dimension(), BlockPos.containing(point), towardPlayer,
				point, true, look.yRot(), look.xRot());
	}

	// ------------------------------------------------------------------------------------------
	// Moving entities and the player
	// ------------------------------------------------------------------------------------------

	private static @Nullable Entity findEntity(MinecraftServer server, UUID id) {
		for (ServerLevel level : server.getAllLevels()) {
			Entity entity = level.getEntity(id);
			if (entity != null) {
				return entity;
			}
		}
		return null;
	}

	/** Where an entity lands for a look target: on the target face / in the target cell, not inside a block. */
	static Vec3 entityTarget(Entity entity, ServerLevel level, CompassState.SavedLook look) {
		EntityDimensions dims = entity.getDimensions(entity.getPose());
		Vec3 base;
		if (look.miss()) {
			base = look.location();
		} else {
			// Same destination as a spawn egg used on the clicked block (SpawnEggItem.useOn): the cell on the
			// clicked side of the block (the block's own cell when it has no collision), centred, and
			// dropped to the surface below by EntityType's Y offset (inverted when the top face was clicked).
			BlockPos clicked = look.blockPos();
			BlockPos spawnPos = level.getBlockState(clicked).getCollisionShape(level, clicked).isEmpty() ? clicked : clicked.relative(look.face());
			boolean movedUp = !spawnPos.equals(clicked) && look.face() == Direction.UP;
			AABB box = dims.makeBoundingBox(new Vec3(spawnPos.getX() + 0.5, spawnPos.getY() + 1.0, spawnPos.getZ() + 0.5));
			base = new Vec3(spawnPos.getX() + 0.5, spawnPos.getY() + spawnYOffset(level, spawnPos, movedUp, box), spawnPos.getZ() + 0.5);
		}
		for (double dy : new double[]{0.0, 1.0, -1.0, 2.0, 3.0}) {
			Vec3 candidate = base.add(0.0, dy, 0.0);
			if (level.noCollision(entity, dims.makeBoundingBox(candidate))) {
				return candidate;
			}
		}
		return base;
	}

	/** EntityType.getYOffset (protected in vanilla): how far above {@code spawnPos} the entity's feet rest. */
	private static double spawnYOffset(ServerLevel level, BlockPos spawnPos, boolean movedUp, AABB entityBox) {
		AABB search = new AABB(spawnPos);
		if (movedUp) {
			search = search.expandTowards(0.0, -1.0, 0.0);
		}
		return 1.0 + net.minecraft.world.phys.shapes.Shapes.collide(Direction.Axis.Y, entityBox, level.getCollisions(null, search), movedUp ? -2.0 : -1.0);
	}

	static @Nullable Entity moveEntity(Entity entity, ServerLevel level, CompassState.SavedLook look) {
		Vec3 target = entityTarget(entity, level, look);
		Entity moved = entity.teleport(new TeleportTransition(level, target, Vec3.ZERO, entity.getYRot(), entity.getXRot(),
				Set.of(), TeleportTransition.DO_NOTHING));
		if (moved != null) {
			moved.resetFallDistance();
		}
		return moved;
	}

	/** Beacon power-select, resampled 5x faster (and pitched up to match). */
	static final SoundEvent TELEPORT_SOUND = SoundEvent.createVariableRangeEvent(HearthAndHeritage.id("compass.teleport"));

	/**
	 * The player's own compass teleport plays the sound at the departure and arrival spots (user
	 * decision, t764u). Left in as a switch so it can be turned back to arrival-only.
	 */
	static final boolean PLAYER_TELEPORT_SOUND_AT_DEPARTURE = true;

	/** Beacon deactivate, resampled 5x faster (and pitched up to match): the death save. */
	static final SoundEvent DEACTIVATE_SOUND = SoundEvent.createVariableRangeEvent(HearthAndHeritage.id("compass.deactivate"));

	/** Beacon activate, resampled 5x faster (and pitched up to match): the death-save cooldown is over. */
	static final SoundEvent ACTIVATE_SOUND = SoundEvent.createVariableRangeEvent(HearthAndHeritage.id("compass.activate"));

	/** 60 seconds. */
	static final int DEATH_SAVE_COOLDOWN_TICKS = 60 * 20;
	/** Health after a death save: 1 heart (2 health points), so the next tick cannot kill the player again. */
	static final float DEATH_SAVE_HEALTH = 2.0F;

	/**
	 * {@code ServerLivingEntityEvents.ALLOW_DEATH}: a player who dies while a recovery compass is anywhere in
	 * their Artifice inventory, the compass is off cooldown, and both markers are saved is not killed.
	 * They go to {@code pos} (the marker a right click would teleport them to) without saving their
	 * current spot, both markers are deleted and the 60 second cooldown starts. Anything else: death
	 * proceeds normally (including when no marker is saved).
	 */
	static boolean allowDeath(LivingEntity entity, DamageSource source, float amount) {
		if (!(entity instanceof ServerPlayer player)) {
			return true;
		}
		ArtificeVault vault = ArtificeServer.vault(player);
		if (vault == null || !hasCompass(vault)) {
			return true;
		}
		CompassState state = state(player);
		if (state.cooldownTicks > 0 || state.pos == null || state.posLook == null) {
			return true;
		}
		ServerLevel destination = player.level().getServer().getLevel(state.pos.dimension());
		if (destination == null) {
			return true;
		}
		CompassState.SavedPos pos = state.pos;
		state.pos = null;
		state.posLook = null;
		state.cooldownTicks = DEATH_SAVE_COOLDOWN_TICKS;
		saveState(player, state);

		player.setHealth(DEATH_SAVE_HEALTH);
		player.clearFire();
		player.teleport(new TeleportTransition(destination, pos.position(), Vec3.ZERO, pos.yRot(), pos.xRot(), Set.of(), TeleportTransition.DO_NOTHING));
		player.resetFallDistance();
		queueSound(destination, pos.position(), DEACTIVATE_SOUND);
		return false;
	}

	private static boolean hasCompass(ArtificeVault vault) {
		for (int i = 0; i < ArtificeVault.SIZE; i++) {
			if (ArtificeItemEffects.get(vault.get(i)) instanceof RecoveryCompassEffect) {
				return true;
			}
		}
		return false;
	}

	/** End of every server tick: counts the death-save cooldowns down; at zero the player hears the activation sound. */
	static void tickCooldowns(MinecraftServer server) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			CompassState state = STATE.get(player);
			if (state == null || state.cooldownTicks <= 0) {
				continue;
			}
			state.cooldownTicks--;
			if (state.cooldownTicks == 0) {
				saveState(player, state);
				player.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(ACTIVATE_SOUND), SoundSource.PLAYERS,
						player.getX(), player.getY(), player.getZ(), 1.0F, 1.0F, player.getRandom().nextLong()));
			}
		}
	}

	private static void teleport(ServerPlayer player, ServerLevel level, CompassState.SavedPos pos) {
		ServerLevel departureLevel = (ServerLevel) player.level();
		Vec3 departure = player.position();
		player.teleport(new TeleportTransition(level, pos.position(), Vec3.ZERO, pos.yRot(), pos.xRot(), Set.of(), TeleportTransition.DO_NOTHING));
		player.resetFallDistance();
		if (PLAYER_TELEPORT_SOUND_AT_DEPARTURE) {
			playTeleportSound(departureLevel, departure);
		}
		// Once per teleport, at the arrival spot, audible to nearby players (no excluded player).
		playTeleportSound(level, pos.position());
	}

	/**
	 * Positions (by block cell and dimension) where the teleport sound already played this tick, so a
	 * right click that moves a selection and then teleports the player never stacks two sounds at the
	 * same spot in the same tick.
	 */
	private static final Set<GlobalPos> PLAYED_THIS_TICK = new HashSet<>();
	private static long playedTick = Long.MIN_VALUE;

	private static void playTeleportSound(ServerLevel level, Vec3 pos) {
		long tick = level.getServer().getTickCount();
		if (tick != playedTick) {
			PLAYED_THIS_TICK.clear();
			playedTick = tick;
		}
		if (!PLAYED_THIS_TICK.add(GlobalPos.of(level.dimension(), BlockPos.containing(pos)))) {
			return;
		}
		// Queued now, played one server tick later (user request, t773u): a sound sent in the same tick as
		// the teleport itself is sometimes not heard.
		queueSound(level, pos, TELEPORT_SOUND);
	}

	/** Plays {@code sound} at {@code pos} in {@code level} on the next server tick (no dedupe). */
	private static void queueSound(ServerLevel level, Vec3 pos, SoundEvent sound) {
		PENDING_SOUNDS.add(new PendingSound(level.getServer(), level, pos, sound, level.getServer().getTickCount()));
	}

	private record PendingSound(MinecraftServer server, ServerLevel level, Vec3 pos, SoundEvent sound, long queuedTick) {
	}

	/** Sounds waiting for the next server tick. Server thread only. */
	private static final List<PendingSound> PENDING_SOUNDS = new ArrayList<>();

	/**
	 * End of each server tick: plays every queued teleport sound from an earlier tick, at the level and
	 * position captured when it was queued. A sound whose level is no longer loaded is dropped.
	 */
	static void flushTeleportSounds(MinecraftServer server) {
		if (PENDING_SOUNDS.isEmpty()) {
			return;
		}
		long now = server.getTickCount();
		java.util.Iterator<PendingSound> it = PENDING_SOUNDS.iterator();
		while (it.hasNext()) {
			PendingSound pending = it.next();
			if (pending.server() == server && pending.queuedTick() >= now) {
				continue; // queued this tick: play it on the next one
			}
			it.remove();
			if (pending.server() != server) {
				continue; // left over from a previous server instance
			}
			ServerLevel level = pending.level();
			if (level.getServer() != server || server.getLevel(level.dimension()) != level) {
				continue;
			}
			Vec3 pos = pending.pos();
			level.playSound(null, pos.x, pos.y, pos.z, pending.sound(), SoundSource.PLAYERS, 1.0F, 1.0F);
		}
	}

	/** Sends the player their own selection (block, or the entity's id in their current level). */
	static void sync(ServerPlayer player) {
		if (player.connection == null || !Net.canSend(player, CompassSelectionPayload.TYPE)) {
			return;
		}
		CompassState state = state(player);
		int entityId = -1;
		if (state.selectedEntity != null) {
			Entity entity = ((ServerLevel) player.level()).getEntity(state.selectedEntity);
			if (entity != null) {
				entityId = entity.getId();
			}
		}
		Net.send(player, new CompassSelectionPayload(Optional.ofNullable(state.selectedBlock), entityId));
	}
}

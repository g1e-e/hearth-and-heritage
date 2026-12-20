package dev.g1ee.hearthandheritage.client.artifice;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.g1ee.hearthandheritage.client.platform.ClientNet;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbitConfig;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbitMath;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbits;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.OrbitLoop;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.Orbiter;
import dev.g1ee.hearthandheritage.network.BeaconConsumePayload;
import dev.g1ee.hearthandheritage.network.BeaconFlightPayload;
import dev.g1ee.hearthandheritage.network.BeaconOrbitPayload;
import dev.g1ee.hearthandheritage.network.BeaconTaskPayload;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Quaternionf;

/**
 * Client view of every nearby player's beacon orbiters. The server sends a snapshot (loop seeds,
 * angles at a tick, orbiters) on change, on tracking start, and every few seconds; in between the client
 * advances the same deterministic orbit math with its own game time, so there are no per-tick packets.
 * Rendered with interpolation between ticks: item models for items, half-size block models for blocks.
 */
public final class ClientBeaconOrbits {
	/** Ticks an owner may be missing from the level before its orbit state is forgotten. */
	private static final int FORGET_AFTER_TICKS = 40;

	private static final Int2ObjectMap<State> STATES = new Int2ObjectOpenHashMap<>();
	private static @Nullable BlockModelResolver blockResolver;
	private static @Nullable ModelManager blockResolverModels;

	private ClientBeaconOrbits() {
	}

	/** An orbiting block flying to its place in a line; the real block arrives from the server at the end. */
	private static final class Flight {
		final @Nullable BlockState state;
		/** An item flight (a consumed ammunition item) instead of a block flight. */
		final ItemStack stack;
		final Vec3 from;
		final Vec3 to;
		final int ticks;
		int age;
		int prevAge;

		Flight(@Nullable BlockState state, ItemStack stack, Vec3 from, Vec3 to, int ticks) {
			this.state = state;
			this.stack = stack;
			this.from = from;
			this.to = to;
			this.ticks = Math.max(1, ticks);
		}
	}

	private static final List<Flight> FLIGHTS = new ArrayList<>();

	private static final class State {
		BeaconOrbits orbits;
		int missingTicks;
		/** Continuous client clock (game time + partial tick) of the last rendered frame; -1 before the first. */
		double lastRenderTime = -1.0;
		/** The ring's smoothed anchor (centre and plane yaw, degrees); null until the first frame. */
		@Nullable Vec3 ringPos;
		double ringYaw;
		/** Smoothed ring plane tilt (degrees). */
		double ringTilt;
		/** The partial tick of the last rendered frame (to line up the client's own tick with the frames). */
		double lastPartial;
		/** Combat flights (intercept, shield, attack) by orbiter id; purely a function of time. */
		final Map<Long, Task> tasks = new HashMap<>();
		/** Client-side visuals per orbiter, keyed by the orbiter's stable id. */
		final Map<Long, Visual> visuals = new HashMap<>();

		State(BeaconOrbits orbits) {
			this.orbits = orbits;
		}

		/** Per loop, radians per tick the client adds to blend a server phase correction (decays). */
		double[] correction = new double[0];
		/** Per loop, the latest server angle at {@link #serverTick} (from the last packet), and that tick. */
		double[] serverAngle = new double[0];
		long[] serverTick = new long[0];
		/** Per loop, the client's own tick-end angle at the client's game time {@link #lastTickNow}. */
		double[] localAngle = new double[0];
		long lastTickNow = Long.MIN_VALUE;
	}

	/** An orbiter's combat flight: out to the target, hold, back to its (moving) slot. */
	private static final class Task {
		final int kind;
		final long start;
		final int out;
		final int hold;
		final int back;
		final Vec3 point;
		final int targetId;

		Task(BeaconTaskPayload p) {
			this.kind = p.kind();
			this.start = p.start();
			this.out = Math.max(1, p.out());
			this.hold = Math.max(0, p.hold());
			this.back = Math.max(1, p.back());
			this.point = p.point();
			this.targetId = p.targetId();
		}

		double total() {
			return this.out + this.hold + this.back;
		}

		/** 0 at the slot, 1 at the target, eased on continuous time. */
		double fraction(double time) {
			double e = time - this.start;
			if (e <= 0.0) {
				return 0.0;
			}
			if (e < this.out) {
				return ease(e / this.out);
			}
			if (e < this.out + this.hold) {
				return 1.0;
			}
			return 1.0 - ease(Math.min(1.0, (e - this.out - this.hold) / this.back));
		}

		boolean pastTarget(double time) {
			return time - this.start < this.out + this.hold;
		}

		Vec3 target(ClientLevel level, Vec3 ownerCenter, float partial) {
			if (this.kind == 1) {
				return ownerCenter.add(this.point); // shield: relative to the owner
			}
			if (this.kind == 2 && level.getEntity(this.targetId) instanceof Entity entity && !entity.isRemoved()) {
				return entity.getPosition(partial).add(0.0, entity.getBbHeight() * 0.5, 0.0);
			}
			return this.point;
		}
	}

	/** Visual state of one orbiter: its animated slot around the loop and its smoothed facing. */
	private static final class Visual {
		/** Slot fraction (turns) the current ease started from, and where it ends. */
		double slotFrom;
		double slotTo;
		long slotStart;
		boolean placed;
		/** Smoothed facing as yaw/pitch (radians). */
		double yaw;
		double pitch;
		boolean facing;
		/** Last rendered world position (for the entry flight direction). */
		@Nullable Vec3 lastPos;
		long lastSeen;
	}

	public static void init() {
		ClientNet.receiver(BeaconOrbitPayload.TYPE, ClientBeaconOrbits::apply);
		ClientNet.receiver(BeaconConsumePayload.TYPE, payload -> FLIGHTS.add(new Flight(null, payload.stack(), payload.from(), payload.to(), payload.ticks())));
		ClientNet.receiver(BeaconFlightPayload.TYPE, payload -> FLIGHTS.add(new Flight(payload.state(), ItemStack.EMPTY, payload.from(),
				Vec3.atCenterOf(payload.target()), payload.ticks())));
		ClientNet.receiver(BeaconTaskPayload.TYPE, payload -> {
			State state = STATES.get(payload.ownerId());
			if (state != null) {
				state.tasks.put(payload.orbiterId(), new Task(payload));
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(ClientBeaconOrbits::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			ClientTorsoPose.clear();
			STATES.clear();
			FLIGHTS.clear();
		});
		LevelRenderEvents.COLLECT_SUBMITS.register(ClientBeaconOrbits::render);
	}

	/** A copy of one item orbiter (not a block) of the player with this entity id, or EMPTY. */
	public static ItemStack firstItemOrbiter(int entityId) {
		State state = STATES.get(entityId);
		if (state != null) {
			for (OrbitLoop loop : state.orbits.loops()) {
				for (Orbiter orbiter : loop.orbiters()) {
					if (!orbiter.isBlock()) {
						return orbiter.stack().copyWithCount(1);
					}
				}
			}
		}
		return ItemStack.EMPTY;
	}

	private static void ensureArrays(State state) {
		int n = state.orbits.loops().size();
		if (state.correction.length != n) {
			state.correction = java.util.Arrays.copyOf(state.correction, n);
			state.localAngle = java.util.Arrays.copyOf(state.localAngle, n);
			double[] sa = new double[n];
			long[] st = new long[n];
			java.util.Arrays.fill(st, Long.MIN_VALUE);
			System.arraycopy(state.serverAngle, 0, sa, 0, Math.min(n, state.serverAngle.length));
			System.arraycopy(state.serverTick, 0, st, 0, Math.min(n, state.serverTick.length));
			state.serverAngle = sa;
			state.serverTick = st;
		}
	}

	/**
	 * The client integrates its own spin. If its clock is behind or ahead of the client game time (for
	 * example a packet whose loops carried server ticks), move the clock to the client game time without
	 * changing the angle, then integrate normally. The angle is a function of the loop's own history, so
	 * the phase stays continuous.
	 */
	private static void rebaseAndAdvance(State state, long now) {
		List<OrbitLoop> loops = state.orbits.loops();
		for (int l = 0; l < loops.size(); l++) {
			OrbitLoop loop = loops.get(l);
			long gap = now - loop.angleTick();
			if (gap < 0 || gap > BeaconOrbitConfig.MAX_CATCH_UP_TICKS) {
				loop.setAngleTick(now);
			}
		}
		state.orbits.advanceTo(now);
	}

	private static void recordLocal(State state, long now) {
		ensureArrays(state);
		List<OrbitLoop> loops = state.orbits.loops();
		for (int l = 0; l < loops.size(); l++) {
			state.localAngle[l] = loops.get(l).angle();
		}
		state.lastTickNow = now;
	}

	/** Adds the decaying phase correction for one tick, so server corrections are blended, never snapped. */
	private static void applyCorrection(State state) {
		ensureArrays(state);
		List<OrbitLoop> loops = state.orbits.loops();
		for (int l = 0; l < loops.size(); l++) {
			double c = state.correction[l];
			if (c == 0.0) {
				continue;
			}
			double step = c * PHASE_CORRECTION_RATE;
			if (Math.abs(c) < 1.0E-5) {
				step = c;
			}
			loops.get(l).setAngle(loops.get(l).angle() + step);
			state.correction[l] = c - step;
		}
	}

	/**
	 * Takes a sync packet: adopts structure (seeds, orbiters, entry data) but keeps the client's own phase.
	 * The server's angle is only compared with the client's own integration; a real difference is blended
	 * in over several ticks instead of snapping. A loop whose seed changed takes the server phase.
	 */
	private static void merge(State state, BeaconOrbits incoming, Minecraft minecraft) {
		BeaconOrbits server = BeaconOrbits.copyOf(incoming);
		boolean[] kept = state.orbits.adoptStructureKeepingPhase(incoming);
		ensureArrays(state);
		if (minecraft.level == null) {
			return;
		}
		long now = minecraft.level.getGameTime();
		List<OrbitLoop> loops = state.orbits.loops();
		for (int l = 0; l < loops.size(); l++) {
			OrbitLoop srv = server.loops().get(l);
			long srvTick = srv.angleTick();
			if (!kept[l]) {
				state.correction[l] = 0.0;
				state.serverTick[l] = srvTick;
				state.serverAngle[l] = srv.angle();
				continue;
			}
			// Advance the server's angle from its tick to the client's game time with the same integration,
			// so the comparison is at the same instant.
			double expected;
			if (now >= srvTick && now - srvTick <= BeaconOrbitConfig.MAX_CATCH_UP_TICKS) {
				srv.advanceTo(l, now);
				expected = srv.angle();
			} else if (now < srvTick) {
				// Server clock ahead of the client's: cannot compare at the same instant without going
				// backwards; the client's own phase stays.
				continue;
			} else {
				continue;
			}
			double local = loops.get(l).angle();
			double diff = wrapAngle(expected - local);
			state.serverTick[l] = srvTick;
			state.serverAngle[l] = expected;
			if (Math.abs(diff) > PHASE_SNAP_THRESHOLD) {
				// Hopelessly out of phase (e.g. after a long stall): take the server phase.
				loops.get(l).setAngle(expected);
				state.correction[l] = 0.0;
			} else if (Math.abs(diff) > PHASE_TOLERANCE) {
				state.correction[l] = diff;
			}
		}
	}

	/** Phase differences below this (radians) are ignored as integration noise. */
	private static final double PHASE_TOLERANCE = 1.0E-4;
	/** Phase differences above this (radians) are taken at once instead of blended. */
	private static final double PHASE_SNAP_THRESHOLD = Math.PI / 2.0;
	/** Fraction of a pending phase correction applied per tick. */
	private static final double PHASE_CORRECTION_RATE = 0.1;

	private static void apply(BeaconOrbitPayload payload) {
		Minecraft minecraft = Minecraft.getInstance();
		if (payload.orbits().isEmpty()) {
			STATES.remove(payload.entityId());
			return;
		}
		State state = STATES.get(payload.entityId());
		if (state == null) {
			state = new State(payload.orbits());
			STATES.put(payload.entityId(), state);
		} else {
			merge(state, payload.orbits(), minecraft);
		}
		if (minecraft.level != null) {
			rebaseAndAdvance(state, minecraft.level.getGameTime());
		}
		ensureArrays(state);
		if (minecraft.level != null) {
			updateSlots(state, minecraft.level.getGameTime());
		}
	}

	private static void tick(Minecraft minecraft) {
		ClientLevel level = minecraft.level;
		if (level == null) {
			STATES.clear();
			FLIGHTS.clear();
			return;
		}
		FLIGHTS.removeIf(flight -> {
			flight.prevAge = flight.age;
			return ++flight.age > flight.ticks;
		});
		long now = level.getGameTime();
		var iterator = STATES.int2ObjectEntrySet().iterator();
		while (iterator.hasNext()) {
			var entry = iterator.next();
			State state = entry.getValue();
			if (level.getEntity(entry.getIntKey()) == null) {
				if (++state.missingTicks > FORGET_AFTER_TICKS) {
					iterator.remove();
				}
				continue;
			}
			state.missingTicks = 0;
			final long finishedBefore = now;
			state.tasks.values().removeIf(task -> finishedBefore > task.start + task.total() + 2);
			rebaseAndAdvance(state, now);
			applyCorrection(state);
			recordLocal(state, now);
			updateSlots(state, now);
		}
	}

	private static double wrapSlot(double d) {
		return d - Math.floor(d + 0.5);
	}

	private static double ease(double t) {
		return t * t * (3.0 - 2.0 * t);
	}

	/** The animated slot fraction of an orbiter at time {@code time} (ticks). */
	private static double slotAt(Visual v, double time) {
		int duration = BeaconOrbitConfig.SPACING_EASE_TICKS;
		if (duration <= 0) {
			return v.slotTo;
		}
		double t = Math.max(0.0, Math.min(1.0, (time - v.slotStart) / duration));
		return v.slotFrom + wrapSlot(v.slotTo - v.slotFrom) * ease(t);
	}

	/** Retargets every orbiter's slot to its even spacing; existing orbiters ease there, new ones start there. */
	private static void updateSlots(State state, long now) {
		List<OrbitLoop> loops = state.orbits.loops();
		for (OrbitLoop loop : loops) {
			List<Orbiter> orbiters = loop.orbiters();
			int count = orbiters.size();
			for (int i = 0; i < count; i++) {
				Orbiter orbiter = orbiters.get(i);
				double target = count > 0 ? (double) i / count : 0.0;
				Visual v = state.visuals.get(orbiter.id());
				if (v == null) {
					v = new Visual();
					v.slotFrom = target;
					v.slotTo = target;
					v.slotStart = now;
					v.placed = true;
					state.visuals.put(orbiter.id(), v);
				} else if (Math.abs(wrapSlot(target - v.slotTo)) > 1.0E-9) {
					v.slotFrom = slotAt(v, now);
					v.slotTo = target;
					v.slotStart = now;
				}
				v.lastSeen = now;
			}
		}
		state.visuals.values().removeIf(v -> now - v.lastSeen > 1);
	}

	private static void render(LevelRenderContext context) {
		if (STATES.isEmpty() && FLIGHTS.isEmpty()) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		ClientLevel level = minecraft.level;
		if (level == null) {
			return;
		}
		float partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(!minecraft.isPaused());
		Vec3 camera = context.levelState().cameraRenderState.pos;
		PoseStack poseStack = context.poseStack();
		SubmitNodeCollector collector = context.submitNodeCollector();
		double spinTime = level.getGameTime() + partial;

		for (Flight flight : FLIGHTS) {
			double t = Math.min(1.0, (flight.prevAge + (flight.age - flight.prevAge) * (double) partial) / flight.ticks);
			double eased = Math.pow(t, BeaconOrbitConfig.LINE_FLIGHT_EASE_POWER);
			Vec3 pos = flight.from.lerp(flight.to, eased);
			double grow = t * t * (3.0 - 2.0 * t);
			Quaternionf spinAngle = new Quaternionf().rotationY((float) (spinTime * BeaconOrbitConfig.SELF_SPIN_SPEED * (1.0 - eased)));
			if (flight.state != null) {
				float scale = (float) (BeaconOrbitConfig.BLOCK_RENDER_SCALE + (1.0 - BeaconOrbitConfig.BLOCK_RENDER_SCALE) * grow);
				submitBlock(minecraft, level, flight.state, pos, camera, spinAngle, scale, poseStack, collector);
			} else {
				float scale = (float) (BeaconOrbitConfig.ITEM_RENDER_SCALE * (1.0 - 0.6 * eased));
				submitItem(minecraft, level, null, flight.stack, pos, camera, spinAngle, scale, poseStack, collector, 0);
			}
		}

		for (Int2ObjectMap.Entry<State> entry : STATES.int2ObjectEntrySet()) {
			Entity owner = level.getEntity(entry.getIntKey());
			if (owner == null || owner.isRemoved() || owner.isSpectator()) {
				continue;
			}
			State state = entry.getValue();
			long now = level.getGameTime();
			// Continuous render clock: client game time + partial tick. If it went backwards (a tick/frame
			// ordering quirk, pause), hold the last time so the orbit never steps backwards.
			double time = spinTime;
			if (state.lastRenderTime >= 0.0 && time < state.lastRenderTime && state.lastRenderTime - time < 1.0) {
				time = state.lastRenderTime;
			}
			double frameDt = state.lastRenderTime < 0.0 ? 1.0 : Math.max(0.0, time - state.lastRenderTime);
			state.lastRenderTime = time;
			state.lastPartial = partial;
			Vec3 center = owner.getPosition(partial).add(0.0, owner.getBbHeight() * BeaconOrbitConfig.CHEST_HEIGHT_FRACTION, 0.0);
			// The ring: centred behind the head, in the vertical plane perpendicular to the BODY yaw. Its anchor
			// (centre and plane yaw) follows the torso with a very slight exponential drag on continuous time.
			double bodyYaw = owner instanceof LivingEntity living ? Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot) : owner.getYRot();
			LivingEntity livingOwner = owner instanceof LivingEntity le ? le : null;
			// Torso transform (player space, feet origin): the captured rendered torso when fresh (whole-model
			// rotation plus the body part pose, so modded poses count), else the vanilla-computed fallback.
			org.joml.Matrix4f torso = livingOwner == null ? null : ClientTorsoPose.torso(owner.getId());
			if (torso == null && livingOwner != null) {
				torso = BeaconOrbitMath.serverTorso(livingOwner, (float) bodyYaw, partial);
			}
			// Total torso pitch for the plane tilt, read from the same torso transform.
			double torsoPitch = torso == null ? 0.0 : BeaconOrbitMath.torsoPitchOf(torso, bodyYaw);
			double targetTilt = BeaconOrbitMath.ringTilt(torsoPitch);
			Vec3 feet = owner.getPosition(partial);
			Vec3 targetRing = torso == null ? feet.add(0.0, owner.getEyeHeight() - BeaconOrbitConfig.RING_HEIGHT_BELOW_EYE, 0.0)
					: feet.add(BeaconOrbitMath.torsoPoint(torso, BeaconOrbitMath.torsoLocalCenter()));
			if (state.ringPos == null || state.ringPos.distanceToSqr(targetRing) > RING_SNAP_DISTANCE * RING_SNAP_DISTANCE
					|| Math.abs(Mth.wrapDegrees(bodyYaw - state.ringYaw)) > RING_SNAP_YAW) {
				state.ringPos = targetRing; // first frame, teleport or a big jump
				state.ringYaw = bodyYaw;
				state.ringTilt = targetTilt;
			} else if (frameDt > 0.0) {
				double kp = followFactor(BeaconOrbitConfig.RING_FOLLOW_POSITION_SMOOTHING, frameDt);
				double ky = followFactor(BeaconOrbitConfig.RING_FOLLOW_YAW_SMOOTHING, frameDt);
				state.ringYaw += Mth.wrapDegrees(bodyYaw - state.ringYaw) * ky;
				state.ringTilt += (targetTilt - state.ringTilt) * ky;
				state.ringPos = state.ringPos.lerp(targetRing, kp);
			}
			Vec3 ringBase = state.ringPos;
			double ringYaw = state.ringYaw;
			double ringTilt = state.ringTilt;
			List<OrbitLoop> loops = state.orbits.loops();
			for (int l = 0; l < loops.size(); l++) {
				OrbitLoop loop = loops.get(l);
				List<Orbiter> orbiters = loop.orbiters();
				int count = orbiters.size();
				// Spin angle as a closed-form function of continuous time (the integrated tick angle plus the
				// fraction of the current tick's step), not an interpolation between tick snapshots.
				double angle = loop.angleAt(l, time);
				double look = BeaconOrbitConfig.FACING_LOOKAHEAD_TICKS;
				for (int i = 0; i < count; i++) {
					Orbiter orbiter = orbiters.get(i);
					Visual v = state.visuals.get(orbiter.id());
					if (v == null) {
						v = new Visual();
						double target = (double) i / count;
						v.slotFrom = target;
						v.slotTo = target;
						v.slotStart = now;
						v.lastSeen = now;
						state.visuals.put(orbiter.id(), v);
					}
					double slot = slotAt(v, time);
					Vec3 ringL = ringBase.add(ringShift(torso, l));
					Vec3 orbitPos = ringL.add(BeaconOrbitMath.toWorld(BeaconOrbitMath.offsetAt(loop.waves(), l, angle, time, i, slot), ringYaw, ringTilt));
					// Tangent within the ring plane: where this slot moves over the lookahead (same anchor, so owner movement is excluded).
					Vec3 orbitLater = ringL.add(BeaconOrbitMath.toWorld(BeaconOrbitMath.offsetAt(loop.waves(), l, angle + BeaconOrbitMath.angularStep(loop.waves(), l, time) * look, time + look, i, slotAt(v, time + look)), ringYaw, ringTilt));
					Vec3 pos = orbitPos;
					Vec3 direction = orbitLater.subtract(orbitPos);
					// Blocks entering the orbit (picked up, or a line block returning) start at full block size
					// and shrink to the orbit size during the entry flight.
					float blockScale = BeaconOrbitConfig.BLOCK_RENDER_SCALE;
					// Entry animation: fly from where it was picked up (block position, or the player's chest) to the moving slot.
					if (orbiter.entryFrom() != null && BeaconOrbitConfig.ENTRY_FLIGHT_TICKS > 0) {
						double elapsed = time - orbiter.entryTick();
						if (elapsed >= -1.0 && elapsed < BeaconOrbitConfig.ENTRY_FLIGHT_TICKS) {
							int ticks = BeaconOrbitConfig.ENTRY_FLIGHT_TICKS;
							double t = Math.max(0.0, Math.min(1.0, elapsed / ticks));
							double eased = 1.0 - Math.pow(1.0 - t, BeaconOrbitConfig.ENTRY_FLIGHT_EASE_POWER);
							pos = orbiter.entryFrom().lerp(orbitPos, eased);
							double t2 = Math.min(1.0, t + BeaconOrbitConfig.FACING_LOOKAHEAD_TICKS / ticks);
							double eased2 = 1.0 - Math.pow(1.0 - t2, BeaconOrbitConfig.ENTRY_FLIGHT_EASE_POWER);
							Vec3 later = orbiter.entryFrom().lerp(orbitLater, eased2);
							direction = later.subtract(pos);
							blockScale = (float) (1.0 + (BeaconOrbitConfig.BLOCK_RENDER_SCALE - 1.0) * eased);
						}
					}
					// Combat flight (intercept, shield, attack): out to the target and back to the moving slot.
					Task task = state.tasks.get(orbiter.id());
					if (task != null && time - task.start < task.total()) {
						Vec3 target = task.target(level, center, partial);
						pos = orbitPos.lerp(target, task.fraction(time));
						direction = task.pastTarget(time) ? target.subtract(pos) : orbitPos.subtract(pos);
						if (direction.lengthSqr() < 1.0E-8) {
							direction = target.subtract(orbitPos);
						}
					}
					Quaternionf facing = updateFacing(v, direction, frameDt);
					submit(minecraft, level, owner, orbiter, pos, camera, facing, poseStack, collector, (int) orbiter.id(), blockScale);
				}
			}
		}
	}

	/**
	 * Turns the smoothed facing toward {@code direction} (the motion over a short lookahead), easing by
	 * {@link BeaconOrbitConfig#FACING_SMOOTHING} per tick so reversals turn around instead of flipping.
	 * Returns the rotation that maps the model's front (+Z) onto that facing.
	 */
	private static Quaternionf updateFacing(Visual v, Vec3 direction, double frameDt) {
		if (direction.lengthSqr() > 1.0E-10) {
			Vec3 d = direction.normalize();
			double targetYaw = StrictMath.atan2(d.x, d.z);
			double targetPitch = -StrictMath.asin(Math.max(-1.0, Math.min(1.0, d.y)));
			if (!v.facing) {
				v.yaw = targetYaw;
				v.pitch = targetPitch;
				v.facing = true;
			} else {
				// Smoothing scaled by the real frame time (in ticks); yaw takes the shorter way round.
				// Exponential smoothing, frame-rate independent; yaw takes the shorter way round.
				double k = 1.0 - Math.exp(Math.log(1.0 - BeaconOrbitConfig.FACING_SMOOTHING) * Math.min(4.0, frameDt));
				v.yaw += wrapAngle(targetYaw - v.yaw) * k;
				v.pitch += (targetPitch - v.pitch) * k;
			}
		}
		return new Quaternionf().rotationY((float) v.yaw).rotateX((float) v.pitch);
	}

	/** Ring anchor drag: blend factor for a time constant of {@code tau} ticks over {@code dt} ticks (0 tau = rigid). */
	private static double followFactor(double tau, double dt) {
		return tau <= 0.0 ? 1.0 : 1.0 - Math.exp(-Math.min(dt, 8.0) / tau);
	}

	private static final double RING_SNAP_DISTANCE = 4.0;
	private static final double RING_SNAP_YAW = 120.0;

	/** World offset from the base ring centre to ring {@code l}'s centre (its torso-local forward offset). */
	private static Vec3 ringShift(org.joml.Matrix4f torso, int l) {
		if (torso == null) {
			return Vec3.ZERO;
		}
		return BeaconOrbitMath.torsoPoint(torso, BeaconOrbitMath.torsoLocalCenter(l)).subtract(BeaconOrbitMath.torsoPoint(torso, BeaconOrbitMath.torsoLocalCenter()));
	}

	private static double wrapAngle(double a) {
		double w = (a + Math.PI) % (Math.PI * 2.0);
		if (w < 0.0) {
			w += Math.PI * 2.0;
		}
		return w - Math.PI;
	}

	private static void submit(Minecraft minecraft, ClientLevel level, Entity owner, Orbiter orbiter, Vec3 pos, Vec3 camera,
			Quaternionf facing, PoseStack poseStack, SubmitNodeCollector collector, int seed, float blockScale) {
		if (orbiter.block() != null) {
			submitBlock(minecraft, level, orbiter.block(), pos, camera, facing, blockScale, poseStack, collector);
			return;
		}
		submitItem(minecraft, level, owner, orbiter.stack(), pos, camera, facing, BeaconOrbitConfig.ITEM_RENDER_SCALE, poseStack, collector, seed);
	}

	private static void submitItem(Minecraft minecraft, ClientLevel level, @Nullable Entity owner, ItemStack stack, Vec3 pos, Vec3 camera,
			@Nullable Quaternionf facing, float scale, PoseStack poseStack, SubmitNodeCollector collector, int seed) {
		int light = LevelRenderer.getLightCoords(level, BlockPos.containing(pos));
		poseStack.pushPose();
		poseStack.translate(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z);
		if (facing != null) {
			poseStack.mulPose(facing);
		}
		poseStack.scale(scale, scale, scale);
		// Lay the flat item sprite horizontally (like a dropped item seen from above), front toward +Z.
		poseStack.mulPose(new Quaternionf().rotationX((float) (Math.PI / 2.0)));
		ItemStackRenderState renderState = new ItemStackRenderState();
		minecraft.getItemModelResolver().updateForTopItem(renderState, stack, ItemDisplayContext.FIXED, level,
				owner instanceof ItemOwner itemOwner ? itemOwner : null, seed);
		if (!renderState.isEmpty()) {
			renderState.submit(poseStack, collector, light, OverlayTexture.NO_OVERLAY, 0);
		}
		poseStack.popPose();
	}

	private static void submitBlock(Minecraft minecraft, ClientLevel level, BlockState state, Vec3 pos, Vec3 camera, @Nullable Quaternionf facing,
			float scale, PoseStack poseStack, SubmitNodeCollector collector) {
		int light = LevelRenderer.getLightCoords(level, BlockPos.containing(pos));
		poseStack.pushPose();
		poseStack.translate(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z);
		if (facing != null) {
			poseStack.mulPose(facing);
		}
		poseStack.scale(scale, scale, scale);
		poseStack.translate(-0.5, -0.5, -0.5);
		BlockModelRenderState renderState = new BlockModelRenderState();
		blockResolver(minecraft).update(renderState, state, BlockDisplayContext.create());
		if (!renderState.isEmpty()) {
			renderState.submit(poseStack, collector, light, OverlayTexture.NO_OVERLAY, 0);
		}
		poseStack.popPose();
	}

	private static BlockModelResolver blockResolver(Minecraft minecraft) {
		ModelManager models = minecraft.getModelManager();
		if (blockResolver == null || blockResolverModels != models) {
			blockResolver = new BlockModelResolver(models);
			blockResolverModels = models;
		}
		return blockResolver;
	}
}

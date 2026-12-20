package dev.g1ee.hearthandheritage.heritage.artifice;

import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbitConfig;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbitMath;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbits;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.OrbitLoop;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.Orbiter;
import dev.g1ee.hearthandheritage.network.BeaconTaskPayload;
import dev.g1ee.hearthandheritage.platform.Net;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative orbiter combat: projectile interception, the melee shield and the counterattack.
 * An orbiter doing one of these is "busy" (out of its slot) for a short, time-defined flight; none of them
 * consumes it. Flights live only in memory (never saved): after a logout, death or dimension change the
 * orbiter is simply back in its slot. Clients animate the flights from {@link BeaconTaskPayload}.
 */
public final class BeaconCombat {
	static final int KIND_INTERCEPT = 0;
	static final int KIND_SHIELD = 1;
	static final int KIND_ATTACK = 2;

	/** One out-of-slot flight of one orbiter. */
	private static final class Task {
		final int kind;
		final long orbiterId;
		final long start;
		final int out;
		final int hold;
		final int back;
		final Vec3 point;
		final int targetId;
		@Nullable UUID projectile;
		boolean fired;

		Task(int kind, long orbiterId, long start, int out, int hold, int back, Vec3 point, int targetId) {
			this.kind = kind;
			this.orbiterId = orbiterId;
			this.start = start;
			this.out = out;
			this.hold = hold;
			this.back = back;
			this.point = point;
			this.targetId = targetId;
		}

		long impact() {
			return this.start + this.out;
		}

		long end() {
			return this.start + this.out + this.hold + this.back;
		}
	}

	private static final Map<UUID, List<Task>> TASKS = new HashMap<>();
	private static final Map<UUID, Long> SHIELD_READY = new HashMap<>();
	/** The player's own melee swing (target id, server tick): only real swings start a counterattack. */
	private static final Map<UUID, long[]> SWINGS = new HashMap<>();
	/** True while an orbiter deals damage, so it is never mistaken for the player's melee. */
	private static boolean orbiterDamage;

	private BeaconCombat() {
	}

	// ------------------------------------------------------------------------------------------
	// Busy / free
	// ------------------------------------------------------------------------------------------

	/** Whether the orbiter is out of its slot on a combat flight. */
	static boolean isBusy(ServerPlayer player, Orbiter orbiter) {
		List<Task> tasks = TASKS.get(player.getUUID());
		if (tasks == null) {
			return false;
		}
		for (Task task : tasks) {
			if (task.orbiterId == orbiter.id()) {
				return true;
			}
		}
		return false;
	}

	/** Busy, or still flying in from its pick-up: not available for ammo, the line or combat. */
	static boolean isFree(ServerPlayer player, Orbiter orbiter, long now) {
		if (isBusy(player, orbiter)) {
			return false;
		}
		return orbiter.entryFrom() == null || now - orbiter.entryTick() >= BeaconOrbitConfig.ENTRY_FLIGHT_TICKS;
	}

	/** An orbiter is leaving the store (used up, picked): its flight ends. */
	static void forget(ServerPlayer player, Orbiter orbiter) {
		List<Task> tasks = TASKS.get(player.getUUID());
		if (tasks != null) {
			tasks.removeIf(task -> task.orbiterId == orbiter.id());
		}
	}

	/** Drops everything the player has in flight (logout, death, dimension change, orbiters gone). */
	static void clear(UUID player) {
		TASKS.remove(player);
		SHIELD_READY.remove(player);
		SWINGS.remove(player);
	}

	static void clearAll() {
		TASKS.clear();
		SHIELD_READY.clear();
		SWINGS.clear();
	}

	private record Slot(Orbiter orbiter, Vec3 pos) {
	}

	private static List<Slot> freeSlots(ServerPlayer player, BeaconOrbits orbits, long now) {
		List<Slot> out = new ArrayList<>();
		List<OrbitLoop> loops = orbits.loops();
		for (int l = 0; l < loops.size(); l++) {
			List<Orbiter> list = loops.get(l).orbiters();
			for (int i = 0; i < list.size(); i++) {
				Orbiter orbiter = list.get(i);
				if (isFree(player, orbiter, now)) {
					out.add(new Slot(orbiter, BeaconServer.slotPos(player, loops.get(l), l, i)));
				}
			}
		}
		return out;
	}

	private static void start(ServerPlayer player, Task task) {
		TASKS.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(task);
		BeaconTaskPayload payload = new BeaconTaskPayload(player.getId(), task.orbiterId, task.kind, task.start, task.out, task.hold,
				task.back, task.point, task.targetId);
		Set<ServerPlayer> viewers = new HashSet<>(PlayerLookup.tracking(player));
		viewers.add(player);
		for (ServerPlayer viewer : viewers) {
			if (Net.canSend(viewer, BeaconTaskPayload.TYPE)) {
				Net.send(viewer, payload);
			}
		}
	}

	private static int flightTicks(double distance) {
		int ticks = (int) Math.ceil(distance / BeaconOrbitConfig.ATTACK_FLIGHT_SPEED);
		return Math.max(BeaconOrbitConfig.ATTACK_MIN_FLIGHT_TICKS, Math.min(BeaconOrbitConfig.ATTACK_MAX_FLIGHT_TICKS, ticks));
	}

	// ------------------------------------------------------------------------------------------
	// Tick
	// ------------------------------------------------------------------------------------------

	static void tick(MinecraftServer server) {
		if (TASKS.isEmpty() && SWINGS.isEmpty() && SHIELD_READY.isEmpty()
				&& !BeaconOrbitConfig.PROJECTILE_INTERCEPT_ENABLED) {
			return;
		}
		// Players who left: their orbiters are simply back in their slots.
		Set<UUID> online = new HashSet<>();
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			online.add(player.getUUID());
		}
		TASKS.keySet().removeIf(id -> !online.contains(id));
		SHIELD_READY.keySet().removeIf(id -> !online.contains(id));
		SWINGS.keySet().removeIf(id -> !online.contains(id));

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player instanceof FakePlayer) {
				continue;
			}
			BeaconOrbits orbits = BeaconServer.activeOrbits(player);
			if (orbits == null) {
				if (TASKS.containsKey(player.getUUID())) {
					clear(player.getUUID());
				}
				continue;
			}
			ServerLevel level = (ServerLevel) player.level();
			long now = level.getGameTime();
			processTasks(level, player, orbits, now);
			if (BeaconOrbitConfig.PROJECTILE_INTERCEPT_ENABLED) {
				intercept(level, player, orbits, now);
			}
		}
	}

	private static void processTasks(ServerLevel level, ServerPlayer player, BeaconOrbits orbits, long now) {
		List<Task> tasks = TASKS.get(player.getUUID());
		if (tasks == null) {
			return;
		}
		Set<Long> present = new HashSet<>();
		for (OrbitLoop loop : orbits.loops()) {
			for (Orbiter orbiter : loop.orbiters()) {
				present.add(orbiter.id());
			}
		}
		Iterator<Task> it = tasks.iterator();
		while (it.hasNext()) {
			Task task = it.next();
			if (!present.contains(task.orbiterId) || now >= task.end()) {
				it.remove();
				continue;
			}
			if (!task.fired && now >= task.impact()) {
				task.fired = true;
				fire(level, player, task);
			}
		}
		if (tasks.isEmpty()) {
			TASKS.remove(player.getUUID());
		}
	}

	/** Passive contact damage from an orbiter: flagged so it is never taken for the player's own melee. */
	static void orbiterHurt(ServerLevel level, LivingEntity target, DamageSource source, float amount) {
		orbiterDamage = true;
		try {
			target.hurtServer(level, source, amount);
		} finally {
			orbiterDamage = false;
		}
	}

	/** The moment an orbiter reaches its target. */
	private static void fire(ServerLevel level, ServerPlayer player, Task task) {
		if (task.kind == KIND_INTERCEPT && task.projectile != null && level.getEntity(task.projectile) instanceof Projectile projectile
				&& !projectile.isRemoved()) {
			Vec3 previous = new Vec3(projectile.xo, projectile.yo, projectile.zo);
			double radius = BeaconOrbitConfig.INTERCEPT_CONTACT_RADIUS + projectile.getBbWidth() / 2.0;
			if (BeaconServer.segmentDistanceSqr(previous, projectile.position(), task.point) <= radius * radius) {
				projectile.discard();
				level.sendParticles(ParticleTypes.CRIT, task.point.x, task.point.y, task.point.z, 6, 0.15, 0.15, 0.15, 0.1);
				level.playSound(null, task.point.x, task.point.y, task.point.z, SoundEvents.CHAIN_HIT, SoundSource.PLAYERS, 0.8F, 1.4F);
			}
		} else if (task.kind == KIND_ATTACK && level.getEntity(task.targetId) instanceof LivingEntity target && target.isAlive()
				&& target != player && target.distanceTo(player) <= BeaconOrbitConfig.COUNTERATTACK_MAX_DISTANCE + 4.0) {
			if (BeaconOrbitConfig.ATTACK_IGNORES_INVULNERABILITY_FRAMES) {
				target.invulnerableTime = 0;
			}
			orbiterDamage = true;
			try {
				target.hurtServer(level, player.damageSources().playerAttack(player), BeaconOrbitConfig.ORBITER_DAMAGE);
			} finally {
				orbiterDamage = false;
			}
			level.playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.PLAYER_ATTACK_WEAK, SoundSource.PLAYERS, 0.8F, 1.2F);
		}
	}

	// ------------------------------------------------------------------------------------------
	// 1. Projectile interception
	// ------------------------------------------------------------------------------------------

	private static void intercept(ServerLevel level, ServerPlayer player, BeaconOrbits orbits, long now) {
		Vec3 center = BeaconServer.center(player);
		double reach = BeaconOrbitMath.protectRadius() + BeaconOrbitConfig.INTERCEPT_MARGIN;
		AABB area = new AABB(center, center).inflate(reach + BeaconOrbitConfig.INTERCEPT_SEARCH_RANGE);
		List<Projectile> projectiles = level.getEntitiesOfClass(Projectile.class, area, e -> !e.isRemoved() && e.getOwner() != player);
		if (projectiles.isEmpty()) {
			return;
		}
		List<Task> tasks = TASKS.computeIfAbsent(player.getUUID(), k -> new ArrayList<>());
		Set<UUID> assigned = new HashSet<>();
		int interceptors = 0;
		for (Task task : tasks) {
			if (task.kind == KIND_INTERCEPT) {
				interceptors++;
				if (task.projectile != null) {
					assigned.add(task.projectile);
				}
			}
		}
		List<Slot> free = null;
		for (Projectile projectile : projectiles) {
			if (interceptors >= BeaconOrbitConfig.INTERCEPT_MAX_SIMULTANEOUS) {
				break;
			}
			if (assigned.contains(projectile.getUUID())) {
				continue;
			}
			Vec3 velocity = projectile.getDeltaMovement();
			if (velocity.lengthSqr() < 0.01 || velocity.dot(center.subtract(projectile.position())) <= 0.0) {
				continue; // standing still, or not heading toward the player
			}
			if (free == null) {
				free = freeSlots(player, orbits, now);
			}
			if (free.isEmpty()) {
				return;
			}
			Vec3 position = projectile.position();
			for (int k = 1; k <= BeaconOrbitConfig.INTERCEPT_PREDICT_TICKS; k++) {
				Vec3 predicted = position.add(velocity.scale(k));
				double distance = predicted.distanceTo(center);
				if (distance > reach) {
					continue;
				}
				if (distance < 0.6) {
					break; // already at the player
				}
				Slot best = null;
				double bestDistance = Double.MAX_VALUE;
				for (Slot slot : free) {
					double d = slot.pos().distanceTo(predicted);
					if (d <= BeaconOrbitConfig.INTERCEPT_FLIGHT_SPEED * k + 0.5 && d < bestDistance) {
						best = slot;
						bestDistance = d;
					}
				}
				if (best != null) {
					int back = flightTicks(bestDistance);
					Task task = new Task(KIND_INTERCEPT, best.orbiter().id(), now, k, BeaconOrbitConfig.INTERCEPT_HOLD_TICKS, back, predicted, -1);
					task.projectile = projectile.getUUID();
					start(player, task);
					free.remove(best);
					interceptors++;
					break;
				}
			}
		}
	}

	// ------------------------------------------------------------------------------------------
	// 2. Melee shield
	// ------------------------------------------------------------------------------------------

	private static boolean isMelee(DamageSource source) {
		if (source.getDirectEntity() == null || source.getDirectEntity() != source.getEntity()) {
			return false; // projectiles and other indirect damage
		}
		return source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO) || source.is(DamageTypes.PLAYER_ATTACK)
				|| source.is(DamageTypes.STING) || source.is(DamageTypes.MACE_SMASH);
	}

	/**
	 * ALLOW_DAMAGE hook: true when orbiters blocked this melee hit (it must be cancelled completely).
	 */
	public static boolean tryShield(ServerPlayer player, DamageSource source, float amount) {
		if (!BeaconOrbitConfig.MELEE_SHIELD_ENABLED || amount <= 0.0F || !isMelee(source)) {
			return false;
		}
		Entity attacker = source.getDirectEntity();
		if (!(attacker instanceof LivingEntity) || attacker == player
				|| attacker.distanceTo(player) > BeaconOrbitConfig.MELEE_SHIELD_MAX_ATTACK_DISTANCE) {
			return false;
		}
		ServerLevel level = (ServerLevel) player.level();
		long now = level.getGameTime();
		if (SHIELD_READY.getOrDefault(player.getUUID(), Long.MIN_VALUE) > now || player.isInvulnerableTo(level, source)) {
			return false;
		}
		BeaconOrbits orbits = BeaconServer.activeOrbits(player);
		if (orbits == null) {
			return false;
		}
		List<Slot> free = freeSlots(player, orbits, now);
		if (free.isEmpty()) {
			return false;
		}
		Vec3 center = BeaconServer.center(player);
		Vec3 toward = attacker.getBoundingBox().getCenter().subtract(center);
		Vec3 dir = toward.lengthSqr() < 1.0E-6 ? player.getLookAngle() : toward.normalize();
		Vec3 side = new Vec3(-dir.z, 0.0, dir.x);
		side = side.lengthSqr() < 1.0E-6 ? new Vec3(1.0, 0.0, 0.0) : side.normalize();
		// "Up" within the plane facing the attacker (perpendicular to dir and side).
		Vec3 up = dir.cross(side);
		up = up.lengthSqr() < 1.0E-6 ? new Vec3(0.0, 1.0, 0.0) : up.normalize();
		if (up.y < 0.0) {
			up = up.scale(-1.0);
		}
		Vec3 middle = center.add(dir.scale(BeaconOrbitConfig.MELEE_SHIELD_DISTANCE));
		// The orbiters nearest to the contact point form the shield.
		Vec3 contact = middle;
		free.sort(Comparator.comparingDouble(slot -> slot.pos().distanceToSqr(contact)));
		int count = Math.min(BeaconOrbitConfig.MELEE_SHIELD_MAX_ORBITERS, free.size());
		double spacing = BeaconOrbitConfig.MELEE_SHIELD_SPACING;
		double h = spacing / 2.0;
		// 2x2 square in the plane facing the attacker: {side, up} per slot.
		// 1: centre; 2: side by side; 3: an L (top row + bottom left); 4: the full square.
		double[][] shape = switch (count) {
			case 1 -> new double[][] {{0.0, 0.0}};
			case 2 -> new double[][] {{-h, 0.0}, {h, 0.0}};
			case 3 -> new double[][] {{-h, h}, {h, h}, {-h, -h}};
			default -> new double[][] {{-h, h}, {h, h}, {-h, -h}, {h, -h}};
		};
		// The extra orbiters beyond 4 (if the max is raised) go into the middle.
		for (int i = 0; i < count; i++) {
			double[] slot = i < shape.length ? shape[i] : new double[] {0.0, 0.0};
			double lateral = slot[0];
			Vec3 vertical = up.scale(slot[1]);
			Vec3 offset = middle.add(side.scale(lateral)).add(vertical).subtract(center);
			start(player, new Task(KIND_SHIELD, free.get(i).orbiter().id(), now, BeaconOrbitConfig.SHIELD_OUT_TICKS,
					BeaconOrbitConfig.SHIELD_HOLD_TICKS, BeaconOrbitConfig.SHIELD_BACK_TICKS, offset, attacker.getId()));
		}
		SHIELD_READY.put(player.getUUID(), now + BeaconOrbitConfig.MELEE_SHIELD_COOLDOWN_TICKS);
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 1.0F, 0.8F + level.getRandom().nextFloat() * 0.4F);
		return true;
	}

	// ------------------------------------------------------------------------------------------
	// 3. Counterattack
	// ------------------------------------------------------------------------------------------

	/** AttackEntityCallback: the player swings at {@code target} (not fired by orbiter hits). */
	public static void noteSwing(ServerPlayer player, Entity target) {
		SWINGS.put(player.getUUID(), new long[] {target.getId(), player.level().getGameTime()});
	}

	/** AFTER_DAMAGE hook: {@code target} took damage from {@code source}. */
	public static void onDamaged(LivingEntity target, DamageSource source, float damageTaken) {
		if (orbiterDamage || damageTaken <= 0.0F || !BeaconOrbitConfig.COUNTERATTACK_ENABLED
				|| !(source.getDirectEntity() instanceof ServerPlayer player) || source.getEntity() != player
				|| !source.is(DamageTypes.PLAYER_ATTACK) || target == player || player instanceof FakePlayer) {
			return;
		}
		long[] swing = SWINGS.get(player.getUUID());
		long now = player.level().getGameTime();
		if (swing == null || swing[0] != target.getId() || now - swing[1] > 1) {
			return; // not the player's own swing (e.g. another ability's damage)
		}
		if (BeaconServer.activeOrbits(player) == null) {
			return;
		}
		if (!(player.level() instanceof ServerLevel level) || !target.isAlive()
				|| target.distanceTo(player) > BeaconOrbitConfig.COUNTERATTACK_MAX_DISTANCE) {
			return;
		}
		counterattack(level, player, BeaconServer.activeOrbits(player), target, now);
	}

	/** One melee hit sends exactly one free orbiter at the target, unless MAX_ATTACKERS are already in flight. */
	private static void counterattack(ServerLevel level, ServerPlayer player, BeaconOrbits orbits, LivingEntity target, long now) {
		if (orbits == null) {
			return;
		}
		int attackers = 0;
		List<Task> tasks = TASKS.get(player.getUUID());
		if (tasks != null) {
			for (Task task : tasks) {
				if (task.kind == KIND_ATTACK) {
					attackers++;
				}
			}
		}
		if (attackers >= BeaconOrbitConfig.MAX_ATTACKERS) {
			return; // two already in flight: this hit triggers nothing
		}
		List<Slot> free = freeSlots(player, orbits, now);
		if (free.isEmpty()) {
			return;
		}
		Vec3 point = target.getBoundingBox().getCenter();
		Slot best = free.get(0);
		for (Slot slot : free) {
			if (slot.pos().distanceToSqr(point) < best.pos().distanceToSqr(point)) {
				best = slot;
			}
		}
		int ticks = flightTicks(best.pos().distanceTo(point));
		start(player, new Task(KIND_ATTACK, best.orbiter().id(), now, ticks, BeaconOrbitConfig.ATTACK_HOLD_TICKS, ticks, point, target.getId()));
	}
}

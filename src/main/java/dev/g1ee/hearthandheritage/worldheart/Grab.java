package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * One hold of the World Heart's grab. The grabbed terrain has a tip that sits on the player's aim and
 * moves outward exponentially faster. Wherever the tip goes, terrain is drawn along behind it, so the
 * shape is whatever path the aim took. There are no preset shapes.
 *
 * <ul>
 * <li>While the aim points into the ground, the tip rides along its surface and raises a ridge.
 * <li>In the air, the terrain lives off the ground it left: it gets thinner until it runs out.
 * <li>The end is always tapered: blunt when it moves slowly, a long spike when it moves fast.
 * <li>Every block comes out of the real ground, see {@link Ground}.
 * </ul>
 */
final class Grab {
	static final ResourceKey<DamageType> DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE, HearthAndHeritage.id("terrain"));

	private static final double STEP = 0.5;
	/** The most steps in one tick, which only an aim whipped around at full reach goes past. */
	private static final int MAX_STEPS = 1200;
	/** How far up or down the tip follows the surface from one step to the next. */
	private static final int CLIMB = 48;
	private static final int DROP = 3;
	/** Blocks the tip can climb for each block it moves. */
	private static final double STEEPEST = 4.0;
	/** The shortest distance terrain can go through the air before it runs out. */
	private static final double MIN_AIR_LENGTH = 24.0;
	/** Radius gained per block behind the tip: blunt at or below the first speed, sharp from the second. */
	private static final double BLUNT = 1.0;
	private static final double SHARP = 0.22;
	private static final double BLUNT_SPEED = 6.0;
	private static final double SHARP_SPEED = 60.0;
	/** Large terrain is uneven, like a natural hillside. */
	private static final double ROUGH_RADIUS = 3.0;
	private static final double ROUGHNESS = 0.25;
	private static final double PLAYER_ROOM = 0.6;
	/** After letting go, blocks still waiting for someone to move out of the way are given up after this long. */
	private static final int SETTLE_TICKS = 40;

	/** A point the tip went through. */
	private static final class PathPoint {
		final Vec3 at;
		/** Length of the path up to here. */
		final double along;
		final double radius;
		final double sharpness;
		/** The radius that has been filled in so far. */
		double filled = -1.0;

		PathPoint(Vec3 at, double along, double radius, double sharpness) {
			this.at = at;
			this.along = along;
			this.radius = radius;
			this.sharpness = sharpness;
		}
	}

	private final ServerLevel level;
	private final ServerPlayer player;
	private final GrabSettings settings;
	private final SimplexNoise noise;

	private final List<PathPoint> path = new ArrayList<>();
	/** Points before this one are completely filled in. */
	private int firstOpen;
	/** Every block position the new terrain covers, whether it was already ground or not. */
	private final LongOpenHashSet claimed = new LongOpenHashSet();
	/** The blocks this grab has put down. */
	private final LongOpenHashSet placed = new LongOpenHashSet();
	private final LongArrayFIFOQueue waiting = new LongArrayFIFOQueue();
	/** Everything grabs have put down in this level, this one included. */
	private final LongSet shaped;
	private final Ground ground;

	private double size;
	private final double startDistance;
	private double maxDistance;
	private double distance;
	private int age;
	private Vec3 lastEye;
	private Vec3 lastDirection;
	private Vec3 aimedAt;
	private Vec3 tip;
	private double along;
	/** Whether the tip follows the surface rather than being out in the air. */
	private boolean riding = true;
	private double airborne;
	private double airLength;
	private boolean spent;
	/** Blocks per second. */
	private double speed;
	private int settled;

	Grab(ServerPlayer player, Vec3 hit, BlockPos block, double size, GrabSettings settings, LongSet shaped) {
		this.level = player.level();
		this.player = player;
		this.settings = settings;
		this.noise = new SimplexNoise(RandomSource.create(block.asLong()));
		this.size = size;
		this.shaped = shaped;
		this.lastEye = player.getEyePosition();
		this.lastDirection = player.getLookAngle();
		this.startDistance = hit.distanceTo(lastEye);
		this.maxDistance = settings.reach;
		this.distance = startDistance;
		this.aimedAt = lastEye.lerp(hit, 1.0 - 0.01 / Math.max(1.0, hit.distanceTo(lastEye))); // just in front of the block
		this.tip = aimedAt;
		this.ground = new Ground(level, player, claimed, shaped);
		ground.moveTo(block, size + 1.0);
		addPoint(BLUNT);
	}

	ServerLevel level() {
		return level;
	}

	Vec3 tip() {
		return tip;
	}

	/** Blocks per second the tip moved at in the last tick. */
	double speed() {
		return speed;
	}

	/** How far from the player the terrain is being held. */
	double distance() {
		return distance;
	}

	int placedBlocks() {
		return placed.size();
	}

	void setSize(double size) {
		this.size = size;
	}

	/** Moves the tip to where the player is aiming now and draws the terrain there. */
	void tick() {
		ground.newTick();
		age++;
		Vec3 eye = player.getEyePosition();
		Vec3 direction = player.getLookAngle();
		double from = distance;
		double to = Math.min(maxDistance, startDistance + settings.distance(age / 20.0));
		Vec3 target = eye.add(direction.scale(to));
		double moved = target.distanceTo(aimedAt);
		speed = moved * 20.0;
		double sharpness = Mth.clampedMap(speed, BLUNT_SPEED, SHARP_SPEED, BLUNT, SHARP);
		int firstNew = path.size();

		int steps = Math.clamp((int) Math.ceil(moved / STEP), 1, MAX_STEPS);
		boolean turnedAround = direction.dot(lastDirection) < -0.95; // no sensible way between
		for (int i = 1; i <= steps && !spent; i++) {
			double t = (double) i / steps;
			Vec3 between = turnedAround ? direction : lastDirection.lerp(direction, t).normalize();
			double stepDistance = Mth.lerp(t, from, to);
			Vec3 at = lastEye.lerp(eye, t).add(between.scale(stepDistance));
			if (!ground.isLoaded(Mth.floor(at.x), Mth.floor(at.z))) {
				maxDistance = Math.min(maxDistance, distance); // the edge of the loaded world
				continue;
			}
			distance = stepDistance;
			moveTip(at, sharpness);
		}
		lastEye = eye;
		lastDirection = direction;
		aimedAt = eye.add(direction.scale(distance));

		push(firstNew);
		fill();
		place();
	}

	/** Keeps filling in what is left after letting go. Returns false once done. */
	boolean settle() {
		ground.newTick();
		place();
		if (!waiting.isEmpty() && ++settled < SETTLE_TICKS) {
			return true;
		}
		finish();
		return false;
	}

	/** Puts back what could not be inside the terrain. Must be called once at the end, or it would be lost. */
	void finish() {
		ground.putBackLoose(new LongArrayList(placed), occupied());
	}

	// --- the path ---------------------------------------------------------------------------------

	private boolean isGroundAt(double x, int y, double z) {
		BlockPos pos = BlockPos.containing(x, y, z);
		BlockState state = level.getBlockState(pos);
		return !placed.contains(pos.asLong()) && !Ground.isOpen(state) && !Ground.isLoose(level, state);
	}

	/** The surface to follow at this column, starting from the height the tip is at. Infinite when there is none. */
	private double surfaceAt(Vec3 at) {
		int y = Mth.floor(Math.max(at.y, tip.y - DROP));
		if (isGroundAt(at.x, y, at.z)) {
			for (int up = y + 1; up <= y + CLIMB; up++) {
				if (!isGroundAt(at.x, up, at.z)) {
					return up;
				}
			}
			return Double.POSITIVE_INFINITY;
		}
		int bottom = Mth.floor(at.y);
		while (y > bottom && !isGroundAt(at.x, y - 1, at.z)) {
			y--;
		}
		return y > bottom ? y : Double.NEGATIVE_INFINITY;
	}

	private void moveTip(Vec3 aim, double sharpness) {
		Vec3 to = aim;
		boolean wasRiding = riding;
		if (riding || isGroundAt(aim.x, Mth.floor(aim.y), aim.z)) {
			double surface = surfaceAt(aim);
			riding = surface > aim.y;
			if (riding && surface < Double.POSITIVE_INFINITY) {
				// Not straight up a cliff: aimed at a wall, the tip digs in and comes out on top further back.
				double most = Math.max(aim.y, tip.y + Math.max(1.0, tip.distanceTo(aim)) * STEEPEST);
				to = new Vec3(aim.x, Math.min(surface, most), aim.z);
			}
		}
		if (riding) {
			airborne = 0.0;
		} else if (wasRiding) {
			airLength = Math.max(MIN_AIR_LENGTH, settings.reach - distance + 4.0);
		}
		// Climbing a cliff can be a long way in one step.
		Vec3 start = tip;
		double length = start.distanceTo(to);
		int steps = Math.max(1, (int) Math.ceil(length / STEP));
		for (int i = 1; i <= steps && !spent; i++) {
			tip = start.lerp(to, (double) i / steps);
			along += length / steps;
			if (!riding) {
				airborne += length / steps;
				spent = airborne >= airLength;
			}
			addPoint(sharpness);
		}
		if (riding) {
			BlockPos below = BlockPos.containing(tip.x, tip.y - 0.5, tip.z);
			if (Math.sqrt(below.distSqr(ground.center())) > Math.max(4.0, size)) {
				ground.moveTo(below, size + 1.0); // fresh ground to draw from
			}
		}
	}

	private void addPoint(double sharpness) {
		double radius = riding ? size : Math.max(0.5, size * (1.0 - airborne / airLength));
		if (path.isEmpty() || along - path.getLast().along >= Math.max(STEP, radius / 4.0) - 1.0E-6) {
			path.add(new PathPoint(tip, along, radius, sharpness));
		}
	}

	// --- drawing it -------------------------------------------------------------------------------

	/** Widens the terrain along the path as the tip gets further from each point. */
	private void fill() {
		for (int i = firstOpen; i < path.size(); i++) {
			PathPoint point = path.get(i);
			double radius = Math.min(point.radius, 0.5 + (along - point.along) * point.sharpness);
			boolean done = radius >= point.radius;
			if (point.filled < 0.0 || done || radius - point.filled >= 0.25) {
				fill(point, radius);
			}
			if (done && i == firstOpen) {
				firstOpen++;
			}
		}
	}

	private void fill(PathPoint point, double radius) {
		double before = point.filled;
		if (radius <= before) {
			return;
		}
		point.filled = radius;
		claim(BlockPos.containing(point.at)); // keeps even the thinnest terrain in one piece
		if (radius <= 0.5) {
			return;
		}
		boolean rough = point.radius >= ROUGH_RADIUS;
		double most = rough ? radius * (1.0 + ROUGHNESS) : radius;
		double inner = Math.max(0.0, before * (rough ? 1.0 - ROUGHNESS : 1.0) - 1.0);
		double scale = 1.0 / point.radius;
		Vec3 at = point.at;
		for (int y = Mth.floor(at.y - most); y <= Mth.floor(at.y + most); y++) {
			double dy = y + 0.5 - at.y;
			for (int x = Mth.floor(at.x - most); x <= Mth.floor(at.x + most); x++) {
				double dx = x + 0.5 - at.x;
				for (int z = Mth.floor(at.z - most); z <= Mth.floor(at.z + most); z++) {
					double dz = z + 0.5 - at.z;
					double sqr = dx * dx + dy * dy + dz * dz;
					if (sqr > most * most || sqr < inner * inner) {
						continue;
					}
					double edge = rough ? radius * (1.0 + ROUGHNESS * noise.getValue(x * scale, y * scale, z * scale)) : radius;
					if (sqr <= edge * edge) {
						claim(new BlockPos(x, y, z));
					}
				}
			}
		}
	}

	private void claim(BlockPos pos) {
		if (!level.isOutsideBuildHeight(pos) && claimed.add(pos.asLong())) {
			waiting.enqueue(pos.asLong());
		}
	}

	/** Moves ground into the next waiting positions, up to the limit for one tick. */
	private void place() {
		if (waiting.isEmpty()) {
			return;
		}
		LongArrayList batch = new LongArrayList();
		LongArrayList blocked = new LongArrayList();
		LongOpenHashSet occupied = occupied();
		while (!waiting.isEmpty() && batch.size() < settings.blocksPerTick) {
			long packed = waiting.dequeueLong();
			BlockPos pos = BlockPos.of(packed);
			if (occupied.contains(packed)) {
				blocked.add(packed);
			} else if (ground.isLoaded(pos.getX(), pos.getZ()) && level.mayInteract(player, pos)) {
				BlockState state = level.getBlockState(pos);
				if (Ground.isLoose(level, state)) {
					ground.lift(pos, state);
					state = level.getBlockState(pos);
				}
				if (Ground.isOpen(state)) {
					batch.add(packed);
				}
			}
		}
		List<Ground.Taken> taken = new ArrayList<>(ground.take(batch.size()));
		if (taken.size() < batch.size()) {
			waiting.clear(); // no ground left to draw from
			blocked.clear();
			spent = true;
		}
		blocked.forEach(waiting::enqueue);

		// What was on top goes on top again: grass over dirt over stone.
		LongArrayList positions = new LongArrayList(batch.subList(0, taken.size()));
		positions.sort((a, b) -> Integer.compare(BlockPos.getY(b), BlockPos.getY(a)));
		taken.sort(Comparator.comparingInt(Ground.Taken::depth));
		for (int i = 0; i < taken.size(); i++) {
			BlockPos pos = BlockPos.of(positions.getLong(i));
			ground.put(pos, taken.get(i).state(), taken.get(i).data());
			placed.add(positions.getLong(i));
			shaped.add(positions.getLong(i));
		}
	}

	/** Blocks someone is standing in. Terrain never closes on them; it fills in once they are out of the way. */
	private LongOpenHashSet occupied() {
		LongOpenHashSet blocks = new LongOpenHashSet();
		AABB area = new AABB(tip, player.position()).inflate(settings.reach);
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, area, entity -> entity.isAlive() && !entity.isSpectator())) {
			AABB box = entity.getBoundingBox();
			box = entity == player ? box.inflate(PLAYER_ROOM, 0.0, PLAYER_ROOM).expandTowards(0.0, 0.5, 0.0) : box.deflate(1.0E-3);
			for (BlockPos pos : BlockPos.betweenClosed(box)) {
				blocks.add(pos.asLong());
			}
		}
		return blocks;
	}

	// --- what it does to whoever is in the way ----------------------------------------------------

	private void push(int firstNew) {
		if (path.size() <= firstNew) {
			return;
		}
		List<PathPoint> points = path.subList(firstNew, path.size());
		AABB area = new AABB(points.getFirst().at, points.getFirst().at);
		double widest = 0.0;
		for (PathPoint point : points) {
			area = area.minmax(new AABB(point.at, point.at));
			widest = Math.max(widest, point.radius);
		}
		Vec3 before = firstNew > 0 ? path.get(firstNew - 1).at : points.getFirst().at;
		Vec3 motion = points.getLast().at.subtract(before).normalize();
		float damage = (float) Math.min(settings.maxDamage, (speed - settings.safeSpeed) * settings.damagePerSpeed);
		DamageSource source = level.damageSources().source(DAMAGE, player);
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, area.inflate(widest + 1.0), this::canPush)) {
			AABB box = entity.getBoundingBox();
			if (points.stream().noneMatch(point -> box.distanceToSqr(point.at) <= Mth.square(point.radius + 0.5))) {
				continue;
			}
			if (damage > 0.0F) {
				entity.hurtServer(level, source, damage);
			}
			double force = Math.min(2.5, speed / 25.0);
			Vec3 velocity = motion.scale(force).add(0.0, Math.min(0.6, force * 0.4), 0.0);
			entity.setDeltaMovement(entity.getDeltaMovement().scale(0.3).add(velocity));
			entity.hurtMarked = true;
		}
	}

	/** Not the player themselves, their pets, or players they cannot fight. */
	private boolean canPush(LivingEntity entity) {
		if (entity == player || !entity.isAlive() || entity.isSpectator() || entity instanceof ArmorStand) {
			return false;
		}
		if (entity instanceof OwnableEntity pet && pet.getOwner() == player) {
			return false;
		}
		return !(entity instanceof Player other) || player.canHarmPlayer(other);
	}

	/** Something the terrain is made of here, for particles. */
	BlockState material() {
		BlockState state = level.getBlockState(BlockPos.containing(tip));
		return Ground.isOpen(state) ? level.getBlockState(ground.center()) : state;
	}
}

package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.network.GrabMovesPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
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
 * One hold of the World Heart's grab. The player steers a center of gravity: it sits on their aim and moves
 * outward exponentially faster. All along the way it drags the blocks within its radius to itself, see
 * {@link Ground#pull}. They gather around it as a mass that moves with it, and what falls behind is the
 * new terrain. There are no preset shapes.
 *
 * <ul>
 * <li>Slow, it gathers a lot in one place. Fast, the mass is drawn out into a long spike.
 * <li>Along the ground it keeps finding more, so it leaves a wall. Up in the air it lives off what it
 * carries and gets thinner.
 * <li>While the aim points into the ground, the center moves along its surface.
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
	/** What it does at or below the first speed, in blocks per second, and what from the second. */
	private static final double GATHERING_SPEED = 12.0;
	private static final double LAUNCH_SPEED = 60.0;
	/** Blocks pulled in per tick, for each square block of the radius squared. */
	private static final double PULL = 0.75;
	/** The most places it pulls from in one tick. */
	private static final int MAX_PULLS = 8;
	/** The mass leaves most of itself behind over this many blocks. */
	private static final double SHED_LENGTH = 30.0;
	/** Radius gained per block behind the tip once it is launched. */
	private static final double SHARPNESS = 0.22;
	/** How much of the pull's radius is left standing right under the center. */
	private static final double KEEP = 0.4;
	/** On the ground, terrain sits this much of its radius above the surface, or it would only fill its own hollow. */
	private static final double PILE_HEIGHT = 0.8;
	/** Blocks the center moves while that comes and goes. */
	private static final double PILE_CHANGE = 6.0;
	/** Large terrain is uneven, like a natural hillside. */
	private static final double ROUGH_RADIUS = 3.0;
	private static final double ROUGHNESS = 0.25;
	private static final double ROUGH_SCALE = 6.0;
	private static final double PLAYER_ROOM = 0.6;
	/** How long after letting go blocks wait for someone to move out of the way. */
	private static final int SETTLE_TICKS = 40;

	/**
	 * A point the center went through.
	 *
	 * @param along how far along its path that was
	 * @param pile  from 0, where terrain forms around the center, to 1, where it piles up on the ground there
	 */
	private record PathPoint(Vec3 at, double along, double pile) {
		/** The middle of a ball of terrain here. */
		Vec3 middle(double size) {
			return at.add(0.0, pile * PILE_HEIGHT * size, 0.0);
		}
	}

	/** How far from the center players still get to see the blocks move. */
	private static final double SEEN_FROM = 256.0;

	private static int lastId;

	private final int id = ++lastId;
	private final ServerLevel level;
	private final ServerPlayer player;
	private final GrabSettings settings;
	private final SimplexNoise noise;

	private final List<PathPoint> path = new ArrayList<>();
	/** Every block this grab has put down that is still there. */
	private final LongOpenHashSet owned = new LongOpenHashSet();
	/** The part of those that still moves with the center. */
	private final LongOpenHashSet carried = new LongOpenHashSet();
	/** Positions of the terrain left behind that have no block yet. */
	private final LongLinkedOpenHashSet unfilled = new LongLinkedOpenHashSet();
	/** Everything the terrain left behind covers, whether it was already ground or not. */
	private final LongOpenHashSet left = new LongOpenHashSet();
	/** How many blocks the terrain left behind takes, not counting what was ground already. */
	private int leftBlocks;
	/** Blocks pulled out of the world that have not been put down yet. Empty again after nearly every tick. */
	private final List<Ground.Taken> hand = new ArrayList<>();
	/** Where blocks went in this tick, for the clients to show. */
	private final List<GrabMovesPayload.Move> moves = new ArrayList<>();
	/** Everything grabs have put down in this level, this one included. */
	private final LongSet shaped;
	private final Ground ground;

	/** How far the pull reaches. */
	private double radius;
	/** The volume of the shape around the center, which follows how many blocks there are to fill it. */
	private double mass;
	/** From 0, a ball around the center, to 1, a spike behind it. */
	private double drawnOut;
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
	private double pile = 1.0;
	/** Blocks per second. */
	private double speed;
	private int settled;

	Grab(ServerPlayer player, Vec3 hit, BlockPos block, double radius, GrabSettings settings, LongSet shaped) {
		this.level = player.level();
		this.player = player;
		this.settings = settings;
		this.noise = new SimplexNoise(RandomSource.create(block.asLong()));
		this.radius = radius;
		this.shaped = shaped;
		this.lastEye = player.getEyePosition();
		this.lastDirection = player.getLookAngle();
		this.startDistance = hit.distanceTo(lastEye);
		this.maxDistance = settings.reach;
		this.distance = startDistance;
		this.aimedAt = lastEye.lerp(hit, 1.0 - 0.01 / Math.max(1.0, hit.distanceTo(lastEye))); // just in front of the block
		this.tip = aimedAt;
		this.ground = new Ground(level, player, owned, left, shaped, shaped.contains(block.asLong()));
		path.add(new PathPoint(tip, 0.0, pile));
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
		return owned.size();
	}

	void setRadius(double radius) {
		this.radius = radius;
	}

	/** Moves the center to where the player is aiming now, dragging blocks along. */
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
		int firstNew = path.size();
		int steps = Math.clamp((int) Math.ceil(moved / STEP), 1, MAX_STEPS);
		boolean turnedAround = direction.dot(lastDirection) < -0.95; // no sensible way between
		for (int i = 1; i <= steps; i++) {
			double t = (double) i / steps;
			Vec3 between = turnedAround ? direction : lastDirection.lerp(direction, t).normalize();
			double stepDistance = Mth.lerp(t, from, to);
			Vec3 at = lastEye.lerp(eye, t).add(between.scale(stepDistance));
			if (!ground.isLoaded(Mth.floor(at.x), Mth.floor(at.z))) {
				maxDistance = Math.min(maxDistance, distance); // the edge of the loaded world
				continue;
			}
			distance = stepDistance;
			moveTip(at);
		}
		lastEye = eye;
		lastDirection = direction;
		aimedAt = eye.add(direction.scale(distance));

		push(firstNew);
		if (distance >= settings.reach && moved > STEP) {
			// Sweeping around at full reach draws it out as much as the launch did.
			drawnOut = 1.0;
		} else if (distance < settings.reach) {
			drawnOut = Mth.clamp((speed - GATHERING_SPEED) / (LAUNCH_SPEED - GATHERING_SPEED), 0.0, 1.0);
		}
		// Held still at the end of its reach it is done; otherwise it would grow a ball at the tip.
		if (distance < settings.reach || moved > STEP) {
			int most = Math.max(1, Math.min(settings.blocksPerTick / 3, (int) Math.max(8.0, PULL * radius * radius)));
			gather(firstNew, most);
		}
		leaveBehind(firstNew, from < maxDistance);
		shape();
		show(false);
	}

	/** Keeps filling in what is left after letting go. Returns false once done. */
	boolean settle() {
		ground.newTick();
		shape();
		show(false);
		if ((!hand.isEmpty() || !unfilled.isEmpty()) && ++settled < SETTLE_TICKS) {
			return true;
		}
		finish();
		return false;
	}

	/** Puts back what is not in the terrain yet. Must be called once at the end, or it would be lost. */
	void finish() {
		ground.newTick();
		for (int i = 0; i < SETTLE_TICKS && !hand.isEmpty(); i++) {
			shape();
		}
		ground.drop(hand, BlockPos.containing(tip).above());
		hand.clear();
		ground.putBackLoose(new LongArrayList(owned), occupied(), moves);
		show(true);
	}

	/** Tells everyone near what moved, so they see the blocks on their way. */
	private void show(boolean done) {
		List<GrabMovesPayload.Lift> lifted = new ArrayList<>();
		ground.newlyLifted().forEach(thing -> lifted.add(new GrabMovesPayload.Lift(thing.id(), thing.from(), thing.state())));
		hand.forEach(block -> lifted.add(new GrabMovesPayload.Lift(block.id(), block.from(), block.state())));
		GrabMovesPayload payload = new GrabMovesPayload(id, tip, (float) Math.cbrt(3.0 * mass / (4.0 * Math.PI)), List.copyOf(moves), lifted, done);
		moves.clear();
		for (ServerPlayer other : level.players()) {
			if (other.distanceToSqr(tip) < SEEN_FROM * SEEN_FROM) {
				ModNetworking.send(other, payload);
			}
		}
	}

	// --- the path ---------------------------------------------------------------------------------

	private boolean isGroundAt(double x, int y, double z) {
		return ground.wasGround(BlockPos.containing(x, y, z));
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

	private void moveTip(Vec3 aim) {
		Vec3 to = aim;
		if (riding || isGroundAt(aim.x, Mth.floor(aim.y), aim.z)) {
			double surface = surfaceAt(aim);
			riding = surface > aim.y;
			if (riding && surface < Double.POSITIVE_INFINITY) {
				// Not straight up a cliff: aimed at a wall, the tip digs in and comes out on top further back.
				double most = Math.max(aim.y, tip.y + Math.max(1.0, tip.distanceTo(aim)) * STEEPEST);
				to = new Vec3(aim.x, Math.min(surface, most), aim.z);
			}
		}
		// Climbing a cliff can be a long way in one step.
		Vec3 start = tip;
		double length = start.distanceTo(to);
		int steps = Math.max(1, (int) Math.ceil(length / STEP));
		for (int i = 1; i <= steps; i++) {
			tip = start.lerp(to, (double) i / steps);
			along += length / steps;
			pile = Mth.clamp(pile + (riding ? 1.0 : -1.0) * length / steps / PILE_CHANGE, 0.0, 1.0);
			if (along - path.getLast().along() >= STEP - 1.0E-6) {
				path.add(new PathPoint(tip, along, pile));
			}
		}
	}

	// --- the terrain ------------------------------------------------------------------------------

	private double shedLength() {
		return Math.max(SHED_LENGTH, radius * 1.5);
	}

	/** Pulls all along the way it moved in this tick, so that nothing is skipped when it is fast. */
	private void gather(int firstNew, int most) {
		int moved = path.size() - firstNew;
		int pulls = Math.clamp((int) Math.ceil(moved * STEP / radius), 1, MAX_PULLS);
		for (int i = 1; i <= pulls; i++) {
			Vec3 at = i == pulls ? tip : path.get(firstNew + moved * i / pulls).at();
			ground.pull(at, radius, riding, radius * KEEP, Math.max(1, most / pulls), hand);
		}
	}

	/** The part of the carried blocks that falls behind as the center moves on becomes terrain that stays. */
	private void leaveBehind(int firstNew, boolean flying) {
		double supply = carried.size() + hand.size() - unfilled.size();
		double moved = 0.0; // since the last ball
		for (int i = firstNew; i < path.size(); i++) {
			PathPoint point = path.get(i);
			moved += i > 0 ? point.along() - path.get(i - 1).along() : STEP;
			int before = leftBlocks;
			leave(BlockPos.containing(point.at()).asLong()); // keeps even the thinnest terrain in one piece
			double rate = 1.0 / shedLength();
			double kept = 0.0;
			if (flying) {
				// Once launched it keeps enough back to reach all the way out, and runs out like a cone's point.
				double remaining = Math.max(STEP, along - point.along() + maxDistance - distance);
				kept = drawnOut * remaining;
				rate += drawnOut * Math.max(0.0, 3.0 / remaining - rate);
			}
			double shed = Math.max(0.0, supply - kept) * (1.0 - Math.exp(-moved * rate));
			double thickness = Math.sqrt(shed / moved / Math.PI);
			if (moved >= thickness / 4.0 || i == path.size() - 1) {
				if (thickness > 0.5) {
					ball(point.middle(thickness), thickness, point.pile(), (packed, inside) -> leave(packed));
				}
				moved = 0.0;
			}
			int used = leftBlocks - before;
			supply -= used;
			mass = Math.max(0.0, mass - used);
		}
	}

	private void leave(long packed) {
		if (!left.add(packed)) {
			return;
		}
		if (carried.remove(packed)) {
			leftBlocks++;
		} else if (!owned.contains(packed) && Ground.isOpen(level.getBlockState(BlockPos.of(packed)))) {
			unfilled.add(packed);
			leftBlocks++;
		}
	}

	private interface CellConsumer {
		/** @param inside 0 in the middle, 1 at the edge */
		void accept(long packed, double inside);
	}

	/** @param pile above 0, it reaches further down, to stand on the ground under it */
	private void ball(Vec3 at, double size, double pile, CellConsumer cells) {
		if (size <= 0.5) {
			cells.accept(BlockPos.containing(at).asLong(), 0.0);
			return;
		}
		boolean rough = size >= ROUGH_RADIUS;
		double most = rough ? size * (1.0 + ROUGHNESS) : size;
		double down = 1.0 + pile;
		for (int y = Mth.floor(at.y - most * down); y <= Mth.floor(at.y + most); y++) {
			double dy = y + 0.5 - at.y;
			if (dy < 0.0) {
				dy /= down;
			}
			for (int x = Mth.floor(at.x - most); x <= Mth.floor(at.x + most); x++) {
				double dx = x + 0.5 - at.x;
				for (int z = Mth.floor(at.z - most); z <= Mth.floor(at.z + most); z++) {
					double dz = z + 0.5 - at.z;
					double sqr = dx * dx + dy * dy + dz * dz;
					if (sqr > most * most) {
						continue;
					}
					// The unevenness only matters near the edge.
					double edge = rough && sqr > size * size * (1.0 - ROUGHNESS) * (1.0 - ROUGHNESS) ? size * (1.0 + ROUGHNESS * noise.getValue(x / ROUGH_SCALE, y / ROUGH_SCALE, z / ROUGH_SCALE)) : size;
					if (sqr <= edge * edge) {
						cells.accept(BlockPos.asLong(x, y, z), Math.sqrt(sqr) / edge);
					}
				}
			}
		}
	}

	/** Where the carried mass belongs now, from the middle outward. */
	private Long2DoubleOpenHashMap carriedShape() {
		Long2DoubleOpenHashMap shape = new Long2DoubleOpenHashMap();
		CellConsumer add = (packed, inside) -> {
			if (!shape.containsKey(packed) || shape.get(packed) > inside) {
				shape.put(packed, inside);
			}
		};
		// Part of the shape is ground or terrain that is there already, but that must not make it grow without end.
		mass = Math.min(mass, 2.0 * (carried.size() + hand.size()) + 8.0);
		if (mass < 1.0) {
			return shape;
		}
		// A spike needs a path to lie along; what does not fit on it yet stays a ball.
		double spike = mass * drawnOut;
		double widest = Math.cbrt(3.0 * spike / (2.0 * Math.PI * SHARPNESS * SHARPNESS));
		if (widest > along) {
			spike *= along / widest;
			widest = along;
		}
		double ball = Math.cbrt(3.0 * (mass - spike) / (4.0 * Math.PI));
		if (ball > 0.5) {
			ball(new PathPoint(tip, along, pile).middle(ball), ball, pile, add);
		}
		double last = Double.NEGATIVE_INFINITY;
		for (int i = path.size() - 1; i >= 0; i--) {
			PathPoint point = path.get(i);
			double behind = along - point.along();
			if (widest <= 0.0 || behind > 2.0 * widest) {
				break;
			}
			double size = SHARPNESS * (behind <= widest ? behind : 2.0 * widest - behind);
			if (Math.abs(point.along() - last) >= Math.max(STEP, size / 3.0)) {
				last = point.along();
				ball(point.middle(size), Math.max(0.5, size), point.pile(), add);
			}
		}
		return shape;
	}

	private boolean canFill(long packed, LongSet occupied) {
		BlockPos pos = BlockPos.of(packed);
		if (owned.contains(packed) || occupied.contains(packed) || level.isOutsideBuildHeight(pos)
				|| !ground.isLoaded(pos.getX(), pos.getZ()) || !level.mayInteract(player, pos)) {
			return false;
		}
		BlockState state = level.getBlockState(pos);
		return Ground.isOpen(state) || Ground.isLoose(level, state);
	}

	/** Moves blocks to where the terrain is now: first what is left behind, then the mass around the center. */
	private void shape() {
		LongOpenHashSet occupied = occupied();
		LongArrayList fill = new LongArrayList();
		for (LongIterator it = unfilled.iterator(); it.hasNext() && fill.size() < settings.blocksPerTick; ) {
			long packed = it.nextLong();
			if (canFill(packed, occupied)) {
				fill.add(packed);
			} else if (!occupied.contains(packed)) {
				it.remove(); // already ground, or out of the world
			}
		}
		Long2DoubleOpenHashMap shape = carriedShape();
		LongArrayList around = new LongArrayList();
		for (long packed : shape.keySet()) {
			if (!left.contains(packed) && canFill(packed, occupied)) {
				around.add(packed);
			}
		}
		around.sort((a, b) -> Double.compare(shape.get(a), shape.get(b)));
		fill.addAll(around);
		int wanted = fill.size();
		int most = Math.min(wanted, settings.blocksPerTick);

		// All of what the mass has moved away from goes along with it, the furthest first.
		LongArrayList behind = new LongArrayList();
		for (long packed : carried) {
			if (!shape.containsKey(packed)) {
				behind.add(packed);
			}
		}
		if (behind.size() > settings.blocksPerTick - hand.size()) {
			behind.sort((a, b) -> Double.compare(BlockPos.of(b).distToCenterSqr(tip), BlockPos.of(a).distToCenterSqr(tip)));
		}
		for (int i = 0; i < behind.size() && hand.size() < settings.blocksPerTick; i++) {
			long packed = behind.getLong(i);
			carried.remove(packed);
			owned.remove(packed);
			shaped.remove(packed);
			Ground.Taken taken = ground.takeBack(BlockPos.of(packed));
			if (taken != null) {
				hand.add(taken);
			}
		}

		// The shape grows while there are blocks to spare, and shrinks when there are too few to fill it.
		if (hand.size() > wanted) {
			mass += hand.size() - wanted;
		} else if (wanted <= settings.blocksPerTick) {
			mass = Math.max(0.0, mass - (wanted - hand.size()));
		}

		int count = Math.min(most, hand.size());
		LongArrayList positions = new LongArrayList(fill.subList(0, count));
		positions.sort((a, b) -> Integer.compare(BlockPos.getY(b), BlockPos.getY(a)));
		List<Ground.Taken> blocks = new ArrayList<>(hand.subList(0, count));
		hand.subList(0, count).clear();
		blocks.sort(Comparator.comparingInt(Ground.Taken::layer));
		for (int i = 0; i < count; i++) {
			long packed = positions.getLong(i);
			BlockPos pos = BlockPos.of(packed);
			BlockState there = level.getBlockState(pos);
			if (Ground.isLoose(level, there)) {
				ground.lift(pos, there);
			}
			ground.put(pos, blocks.get(i).state(), blocks.get(i).data());
			moves.add(new GrabMovesPayload.Move(blocks.get(i).id(), blocks.get(i).from(), pos, blocks.get(i).state()));
			owned.add(packed);
			shaped.add(packed);
			if (!unfilled.remove(packed)) {
				carried.add(packed);
			}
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
		AABB area = new AABB(points.getFirst().at(), points.getFirst().at());
		for (PathPoint point : points) {
			area = area.minmax(new AABB(point.at(), point.at()));
		}
		double widest = Math.max(1.0, Math.cbrt(3.0 * mass / (4.0 * Math.PI)));
		Vec3 before = firstNew > 0 ? path.get(firstNew - 1).at() : points.getFirst().at();
		Vec3 motion = points.getLast().at().subtract(before).normalize();
		float damage = (float) Math.min(settings.maxDamage, (speed - settings.safeSpeed) * settings.damagePerSpeed);
		DamageSource source = level.damageSources().source(DAMAGE, player);
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, area.inflate(widest + 1.0), this::canPush)) {
			AABB box = entity.getBoundingBox();
			if (points.stream().noneMatch(point -> box.distanceToSqr(point.at()) <= Mth.square(widest + 0.5))) {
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

	/** Something the terrain is made of here, for particles. Air when there is nothing. */
	BlockState material() {
		BlockPos center = BlockPos.containing(tip);
		BlockState state = level.getBlockState(center);
		return Ground.isOpen(state) ? level.getBlockState(center.below()) : state;
	}
}

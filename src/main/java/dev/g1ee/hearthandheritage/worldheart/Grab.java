package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.compat.MovingBlocks;
import dev.g1ee.hearthandheritage.network.GrabMovesPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * One hold of the World Heart's grab. The player takes hold of the ground at the spot they look at and stretches it
 * like clay: it stays one connected piece, from where it was grabbed to where they pull it.
 *
 * <ul>
 * <li>The end follows where the player looks, see {@link #moveCenter}.
 * <li>What is pulled out is a bell when short and gets thinner the longer it is stretched.
 * <li>The blocks for that come from the ground around, which sinks as if it were drawn in. Pushed back, it all returns.
 * </ul>
 */
final class Grab {
	static final ResourceKey<DamageType> DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE, HearthAndHeritage.id("terrain"));

	/** Room between the player and the end when it is as close as it comes. */
	private static final double CLOSEST = 4.0;
	/** How much of the way to where it should be the end goes in one tick, so that it moves softly. */
	private static final double EASE = 0.5;
	/** Less than this is holding the aim still. */
	private static final double STILL = 1.0E-4;
	/** How far around the ground sinks, for each block of radius, and at most. */
	private static final double DRAWN_FROM = 2.0;
	private static final int MAX_DRAWN_FROM = 40;
	/** The most of the ground around that can be drawn in. */
	private static final double MOST_DRAWN = 0.6;
	/** The part of a cylinder that a bell of the same width and height fills. */
	private static final double BELL = 0.2974;
	/** Even the tip is this thick, to stay in one piece. */
	private static final double THINNEST = 0.8;
	private static final int SWAPS = 150;
	private static final SimplexNoise NOISE = new SimplexNoise(RandomSource.create(5L));
	private static final double PLAYER_ROOM = 0.6;
	/** How long after letting go blocks wait for someone to move out of the way. */
	private static final int SETTLE_TICKS = 40;
	/** How far from the center players still get to see the blocks move. */
	private static final double SEEN_FROM = 256.0;

	private static int lastId;

	private final int id = ++lastId;
	private final ServerLevel level;
	private final ServerPlayer player;
	private final GrabSettings settings;

	/** The blocks held around the center, and when each was picked up. */
	private final Long2IntOpenHashMap carried = new Long2IntOpenHashMap();
	/** Every block this grab has put down that is still there, held or dropped. The player looks right through them. */
	private final LongOpenHashSet placed = new LongOpenHashSet();
	/** Blocks that fell off near the center. They are not picked up again before it has moved on. */
	private final LongOpenHashSet dropped = new LongOpenHashSet();
	/** Held blocks that are not in the world right now, for lack of room or time. */
	private final List<Ground.Taken> hand = new ArrayList<>();
	/** Where blocks went in this tick, for the clients to show. */
	private final List<GrabMovesPayload.Move> moves = new ArrayList<>();
	/** The shapes of the blocks just dug up near the center, which the player's look still lands on. */
	private final Long2ObjectOpenHashMap<VoxelShape> hollowed = new Long2ObjectOpenHashMap<>();
	private final Ground ground;

	/** How far the pull reaches. */
	private double radius;
	private Vec3 center;
	/** Where the ground was grabbed, or null while there is nothing to hold. */
	private @Nullable Vec3 anchor;
	/** Which way is out of the ground there. */
	private Vec3 outward = new Vec3(0.0, 1.0, 0.0);
	/** The ground around the anchor, in the order it is drawn in. */
	private final LongArrayList drawn = new LongArrayList();
	private final LongOpenHashSet drawable = new LongOpenHashSet();
	/** What is missing from it now. */
	private final LongOpenHashSet carved = new LongOpenHashSet();
	private Vec3 lastDirection;
	/** How far from the player it is, and was when it last set off. */
	private double distance;
	private double startDistance;
	/** Ticks since then. */
	private int age;
	/** Blocks per second. */
	private double speed;
	private int settled;

	/** @param eye where the player looks from */
	Grab(ServerPlayer player, Vec3 eye, double radius, GrabSettings settings) {
		this.level = player.level();
		this.player = player;
		this.settings = settings;
		this.radius = radius;
		this.lastDirection = player.getLookAngle();
		this.ground = new Ground(level, player, carried.keySet(), dropped, hollowed);
		Hit hit = look(eye, lastDirection);
		// Out in the open it starts as far out as it pulls, not to tear up what the player stands on.
		this.center = hit != null ? hit.at() : eye.add(lastDirection.scale(Math.min(settings.grabRange, 16.0)));
	}

	ServerLevel level() {
		return level;
	}

	Vec3 center() {
		return center;
	}

	/** Blocks per second the center moved at in the last tick. */
	double speed() {
		return speed;
	}

	int heldBlocks() {
		return carried.size() + hand.size();
	}

	int maxBlocks() {
		return settings.maxBlocks(radius);
	}

	void setRadius(double radius) {
		this.radius = radius;
	}

	/** How thick the end is, about. */
	private double size() {
		return Mth.clamp(radius * 0.4, 1.0, 6.0);
	}

	private double closest() {
		return (size() + CLOSEST) * Math.max(1.0, player.getScale());
	}

	/** Moves the center to where the player wants it now, dragging blocks along. */
	void tick(Vec3 eye) {
		ground.newTick();
		Vec3 direction = player.getLookAngle();
		boolean aimMoved = direction.distanceToSqr(lastDirection) > STILL * STILL;
		lastDirection = direction;
		Vec3 before = center;
		boolean pushed = moveCenter(eye, direction);
		speed = before.distanceTo(center) * 20.0;
		if (anchor == null) {
			return;
		}
		push(before, aimMoved || pushed);
		shape();
		show(false);
	}

	/** Keeps filling in what is left after letting go. Returns false once done. */
	boolean settle() {
		ground.newTick();
		speed = 0.0;
		shape();
		show(false);
		if (!hand.isEmpty() && ++settled < SETTLE_TICKS) {
			return true;
		}
		finish();
		return false;
	}

	/** Puts back what is not in the world yet. Must be called once at the end, or it would be lost. */
	void finish() {
		ground.newTick();
		for (int i = 0; i < SETTLE_TICKS && !hand.isEmpty(); i++) {
			shape();
		}
		// Back into the ground, if anything found no place.
		LongOpenHashSet occupied = occupied();
		for (long packed : carved.toLongArray()) {
			if (!hand.isEmpty() && ground.canFill(BlockPos.of(packed), occupied)) {
				put(hand.removeLast(), BlockPos.of(packed));
			}
		}
		ground.drop(hand, BlockPos.containing(center).above());
		hand.clear();
		ground.putBackLoose(new LongArrayList(placed), occupied(), moves);
		show(true);
	}

	/** Tells everyone near what moved, so they see the blocks on their way. */
	private void show(boolean done) {
		List<GrabMovesPayload.Lift> lifted = new ArrayList<>();
		ground.newlyLifted().forEach(thing -> lifted.add(new GrabMovesPayload.Lift(thing.id(), thing.from(), thing.state())));
		hand.forEach(block -> lifted.add(new GrabMovesPayload.Lift(block.id(), block.from(), block.state())));
		GrabMovesPayload payload = new GrabMovesPayload(id, center, (float) size(), List.copyOf(moves), lifted, done);
		moves.clear();
		for (ServerPlayer other : level.players()) {
			if (other.distanceToSqr(center) < SEEN_FROM * SEEN_FROM) {
				ModNetworking.send(other, payload);
			}
		}
	}

	// --- steering ---------------------------------------------------------------------------------

	private record Hit(Vec3 at, Vec3 outward) {
	}

	/** Where the player is looking, or null when there is nothing solid in range. */
	private @Nullable Hit look(Vec3 eye, Vec3 direction) {
		Vec3 end = eye.add(direction.scale(settings.grabRange));
		// The real shapes, so it goes through an open trapdoor or over the low half of a stair.
		BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player) {
			@Override
			public VoxelShape getBlockShape(BlockState state, BlockGetter getter, BlockPos pos) {
				VoxelShape before = hollowed.get(pos.asLong());
				if (before != null) {
					return before;
				}
				return carried.containsKey(pos.asLong()) ? Shapes.empty() : super.getBlockShape(state, getter, pos);
			}
		});
		boolean missed = hit.getType() == HitResult.Type.MISS;
		Vec3 at = missed ? end : MovingBlocks.toWorld(level, hit.getLocation());
		MovingBlocks.Found moving = MovingBlocks.clip(level, eye, at);
		if (moving != null) {
			return new Hit(moving.at(), direction.reverse());
		}
		if (missed) {
			return null;
		}
		boolean turned = at.distanceToSqr(hit.getLocation()) > 1.0; // part of a structure with its own idea of up
		return new Hit(at, turned ? direction.reverse() : hit.getDirection().getUnitVec3());
	}

	/**
	 * It moves away along the aim, very slowly at first and exponentially faster, or back while the player crouches.
	 * Returns whether it is on its way by itself, rather than with the aim.
	 */
	private boolean moveCenter(Vec3 eye, Vec3 direction) {
		if (anchor == null) {
			Hit hit = look(eye, direction);
			center = hit == null ? eye.add(direction.scale(16.0)) : hit.at();
			if (hit != null) {
				takeHold(hit);
				startDistance = distance = eye.distanceTo(center);
			}
			return false;
		}
		double before = distance;
		if (player.isShiftKeyDown()) {
			distance = Math.max(Math.min(distance, closest()), distance - settings.pullSpeed / 20.0);
			// Let go of crouch and it starts out slowly again.
			startDistance = distance;
			age = 0;
		} else {
			distance = Math.max(distance, Math.min(settings.reach, startDistance + settings.distance(++age / 20.0)));
		}
		Vec3 next = center.lerp(aboveGround(eye.add(direction.scale(distance))), EASE);
		// It stops at the edge of the loaded world.
		if (ground.isLoaded(Mth.floor(next.x), Mth.floor(next.z))) {
			center = next;
		} else {
			distance = before;
		}
		return Math.abs(distance - before) > 0.1;
	}

	/** Aimed into the ground, it slides along the surface instead. */
	private Vec3 aboveGround(Vec3 at) {
		BlockPos.MutableBlockPos pos = BlockPos.containing(at).mutable();
		if (!ground.isLoaded(pos.getX(), pos.getZ())) {
			return at;
		}
		int up = 0;
		while (up < settings.reach && !carried.containsKey(pos.asLong()) && (carved.contains(pos.asLong()) || !isGap(pos))) {
			pos.move(Direction.UP);
			up++;
		}
		return up == 0 ? at : new Vec3(at.x, pos.getY(), at.z);
	}

	// --- the blocks -------------------------------------------------------------------------------

	/** Works out which ground is drawn in first: the surface near the anchor, then deeper and further away. */
	private void takeHold(Hit hit) {
		anchor = hit.at();
		int reach = (int) Math.min(MAX_DRAWN_FROM, Math.ceil(radius * DRAWN_FROM));
		BlockPos middle = BlockPos.containing(anchor);
		BlockPos start = BlockPos.containing(anchor.add(hit.outward().scale(0.5)));
		// The open space the anchor faces, not caves below it.
		LongOpenHashSet seen = new LongOpenHashSet();
		LongArrayList edge = new LongArrayList();
		LongArrayList open = new LongArrayList(new long[]{start.asLong()});
		seen.add(start.asLong());
		Vec3 out = Vec3.ZERO;
		BlockPos.MutableBlockPos side = new BlockPos.MutableBlockPos();
		for (int i = 0; i < open.size(); i++) {
			BlockPos pos = BlockPos.of(open.getLong(i));
			if (pos.distSqr(middle) <= 36.0) {
				out = out.add(Vec3.atCenterOf(pos).subtract(anchor));
			}
			for (Direction direction : Direction.values()) {
				side.setWithOffset(pos, direction);
				if (side.distSqr(middle) < reach * reach && ground.isLoaded(side.getX(), side.getZ()) && seen.add(side.asLong())) {
					(isGap(side) ? open : edge).add(side.asLong());
				}
			}
		}
		outward = out.lengthSqr() < 1.0 ? hit.outward() : out.normalize();

		record Place(long at, double turn) {
		}
		List<Place> places = new ArrayList<>();
		for (int depth = 1; !edge.isEmpty() && depth <= reach; depth++) {
			LongArrayList next = new LongArrayList();
			for (long packed : edge) {
				BlockPos pos = BlockPos.of(packed);
				BlockState state = level.getBlockState(pos);
				if (!ground.mayDig(pos, state)) {
					continue;
				}
				double away = pos.distSqr(middle) / (double) (reach * reach);
				double depthHere = depth - 0.5 + 0.4 * noise(pos, 5.0);
				places.add(new Place(packed, depthHere / Math.max(1.0E-3, Math.pow(1.0 - away, 1.5))));
				for (Direction direction : Direction.values()) {
					side.setWithOffset(pos, direction);
					if (side.distSqr(middle) < reach * reach && ground.isLoaded(side.getX(), side.getZ()) && !isGap(side) && seen.add(side.asLong())) {
						next.add(side.asLong());
					}
				}
			}
			edge = next;
		}
		places.sort(Comparator.comparingDouble(Place::turn));
		places.forEach(place -> {
			drawn.add(place.at());
			drawable.add(place.at());
		});
	}

	private boolean isGap(BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return Ground.isOpen(state) || Ground.isLoose(level, state);
	}

	private static double noise(BlockPos pos, double scale) {
		return NOISE.getValue(pos.getX() / scale, pos.getY() / scale, pos.getZ() / scale);
	}

	private void put(Ground.Taken block, BlockPos pos) {
		ground.makeRoom(pos);
		ground.put(pos, block.state(), block.data());
		moves.add(new GrabMovesPayload.Move(block.id(), block.from(), pos, block.state()));
		placed.add(pos.asLong());
	}

	/** Every place the stretched piece takes up now, from the ground to the end.
	 *
	 * @param foot gets the ground it stands on, which does not sink
	 */
	private LongLinkedOpenHashSet stretched(LongOpenHashSet foot) {
		LongLinkedOpenHashSet cells = new LongLinkedOpenHashSet();
		Vec3 pull = center.subtract(anchor);
		if (pull.length() < 0.7) {
			return cells;
		}
		// It leaves the ground straight and then bends over to the end.
		Vec3 bend = anchor.add(pull.scale(0.35)).add(outward.scale(pull.length() * 0.35));
		int steps = (int) Math.ceil(pull.length() * 2.5);
		Vec3[] spine = new Vec3[steps + 1];
		double length = 0.0;
		for (int i = 0; i <= steps; i++) {
			double t = (double) i / steps;
			spine[i] = anchor.scale((1 - t) * (1 - t)).add(bend.scale(2 * t * (1 - t))).add(center.scale(t * t));
			length += i == 0 ? 0.0 : spine[i].distanceTo(spine[i - 1]);
		}
		double volume = Math.min(maxBlocks(), drawn.size() * MOST_DRAWN);
		double width = Math.min(radius * 0.9, Math.sqrt(volume / (Math.PI * BELL * length)));
		for (double depth = radius; depth > 0.0; depth -= 0.5) {
			disc(foot, anchor.subtract(outward.scale(depth)), outward, width * (1.0 + 0.1 * depth));
		}
		double along = 0.0;
		for (int i = 0; i <= steps; i++) {
			along += i == 0 ? 0.0 : spine[i].distanceTo(spine[i - 1]);
			Vec3 way = spine[Math.min(steps, i + 1)].subtract(spine[Math.max(0, i - 1)]).normalize();
			disc(cells, spine[i], way, Math.max(THINNEST, width * 2.0 / Math.PI * Math.acos(Math.sqrt(Math.min(1.0, along / length)))));
		}
		return cells;
	}

	private static void disc(LongSet cells, Vec3 middle, Vec3 axis, double wide) {
		double reach = wide * 1.12 + 0.6;
		for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(middle.subtract(reach, reach, reach)), BlockPos.containing(middle.add(reach, reach, reach)))) {
			double x = pos.getX() + 0.5 - middle.x;
			double y = pos.getY() + 0.5 - middle.y;
			double z = pos.getZ() + 0.5 - middle.z;
			double along = x * axis.x + y * axis.y + z * axis.z;
			if (Math.abs(along) <= 0.6 && x * x + y * y + z * z - along * along <= Mth.square(wide * (1.0 + 0.12 * noise(pos, 6.0)))) {
				cells.add(pos.asLong());
			}
		}
	}

	/** Moves blocks until the ground has the shape it is pulled into now. */
	private void shape() {
		if (anchor == null) {
			return;
		}
		LongOpenHashSet occupied = occupied();
		LongOpenHashSet foot = new LongOpenHashSet();
		LongLinkedOpenHashSet body = stretched(foot);
		LongLinkedOpenHashSet out = new LongLinkedOpenHashSet();
		for (long packed : body) {
			if (out.size() >= drawn.size() * MOST_DRAWN) {
				break;
			}
			if (carried.containsKey(packed) ? !occupied.contains(packed) : !carved.contains(packed) && ground.canFill(BlockPos.of(packed), occupied)) {
				out.add(packed);
			}
		}
		LongLinkedOpenHashSet sunk = new LongLinkedOpenHashSet();
		for (long packed : drawn) {
			if (sunk.size() >= out.size()) {
				break;
			}
			if (!body.contains(packed) && !foot.contains(packed)) {
				sunk.add(packed);
			}
		}

		for (long packed : carried.keySet().toLongArray()) {
			if (!out.contains(packed) && hand.size() < settings.blocksPerTick) {
				lift(packed);
				carried.remove(packed);
			}
		}
		for (long packed : sunk) {
			if (!carved.contains(packed) && hand.size() < settings.blocksPerTick) {
				BlockPos pos = BlockPos.of(packed);
				hollowed.putIfAbsent(packed, level.getBlockState(pos).getCollisionShape(level, pos));
				lift(packed);
				carved.add(packed);
			}
		}

		LongArrayList fill = new LongArrayList();
		for (long packed : carved) {
			if (!sunk.contains(packed) && ground.canFill(BlockPos.of(packed), occupied)) {
				fill.add(packed);
			}
		}
		for (long packed : out) {
			if (!carried.containsKey(packed)) {
				fill.add(packed);
			}
		}
		int count = Math.min(fill.size(), hand.size());
		List<long[]> places = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			long packed = fill.getLong(i);
			places.add(new long[]{packed, exposed(BlockPos.of(packed), body, sunk)});
		}
		// Grass on top, stone inside.
		// Along the pull, so that blocks move on together instead of past each other.
		Vec3 pull = center.subtract(anchor);
		places.sort(Comparator.<long[]>comparingLong(place -> place[1]).thenComparingDouble(place -> along(BlockPos.of(place[0]), pull)));
		List<Ground.Taken> blocks = new ArrayList<>(hand.subList(0, count));
		hand.subList(0, count).clear();
		blocks.sort(Comparator.comparingInt(Ground.Taken::layer).thenComparingDouble(block -> along(block.from(), pull)));
		for (int i = 0; i < count; i++) {
			long packed = places.get(i)[0];
			put(blocks.get(i), BlockPos.of(packed));
			if (!carved.remove(packed)) {
				carried.put(packed, blocks.get(i).age());
			}
		}
		skin(body, sunk);
	}

	private static double along(BlockPos pos, Vec3 way) {
		return pos.getX() * way.x + pos.getY() * way.y + pos.getZ() * way.z;
	}

	private void lift(long packed) {
		placed.remove(packed);
		Ground.Taken block = ground.takeBack(BlockPos.of(packed), 0);
		if (block != null) {
			hand.add(block);
		}
	}

	/** 0 for the top of the ground, 1 for its sides and 2 for inside. */
	private int exposed(BlockPos pos, LongLinkedOpenHashSet body, LongLinkedOpenHashSet sunk) {
		if (!isSolid(pos.above(), body, sunk)) {
			return 0;
		}
		for (Direction direction : Direction.values()) {
			if (direction != Direction.UP && !isSolid(pos.relative(direction), body, sunk)) {
				return 1;
			}
		}
		return 2;
	}

	/** Whether there is ground here once everything is in place. */
	private boolean isSolid(BlockPos pos, LongLinkedOpenHashSet body, LongLinkedOpenHashSet sunk) {
		long packed = pos.asLong();
		if (body.contains(packed)) {
			return true;
		}
		return !sunk.contains(packed) && !carried.containsKey(packed) && (carved.contains(packed) || !isGap(pos));
	}

	/** Brings grass back to the top and soil to the sides, where stretching has buried them. */
	private void skin(LongLinkedOpenHashSet body, LongLinkedOpenHashSet sunk) {
		LongLinkedOpenHashSet places = new LongLinkedOpenHashSet(carried.keySet());
		for (long packed : carved) {
			for (Direction direction : Direction.values()) {
				long side = BlockPos.offset(packed, direction);
				if (drawable.contains(side) && !carved.contains(side)) {
					places.add(side);
				}
			}
		}
		LongArrayList noGrass = new LongArrayList();
		LongArrayList noSoil = new LongArrayList();
		LongArrayList grass = new LongArrayList();
		LongArrayList soil = new LongArrayList();
		for (long packed : places) {
			BlockPos pos = BlockPos.of(packed);
			BlockState state = level.getBlockState(pos);
			if (isGap(pos) || state.hasBlockEntity()) {
				continue;
			}
			int layer = new Ground.Taken(0, 0, pos, state, null).layer();
			int exposed = exposed(pos, body, sunk);
			if (exposed == 0 && layer > 1) {
				noGrass.add(packed);
			} else if (exposed == 1 && layer > 2) {
				noSoil.add(packed);
			} else if (exposed > 0 && layer == 1) {
				grass.add(packed);
			} else if (exposed == 2 && layer == 2) {
				soil.add(packed);
			}
		}
		int swaps = swap(noGrass, grass, SWAPS);
		swap(noSoil, soil, swaps);
	}

	private int swap(LongArrayList to, LongArrayList from, int most) {
		int count = Math.min(most, Math.min(to.size(), from.size()));
		for (int i = 0; i < count; i++) {
			BlockPos first = BlockPos.of(to.getLong(i));
			BlockPos second = BlockPos.of(from.getLong(i));
			Ground.Taken a = ground.takeBack(first, 0);
			Ground.Taken b = ground.takeBack(second, 0);
			if (b != null) {
				put(b, first);
			}
			if (a != null) {
				put(a, second);
			}
		}
		return most - count;
	}

	/** Blocks someone is standing in. Terrain never closes on them; it fills in once they are out of the way. */
	private LongOpenHashSet occupied() {
		LongOpenHashSet blocks = new LongOpenHashSet();
		AABB area = new AABB(anchor == null ? center : anchor, center).inflate(radius * DRAWN_FROM + 4.0).minmax(player.getBoundingBox());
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

	private void push(Vec3 before, boolean steered) {
		Vec3 way = center.subtract(before);
		if (way.lengthSqr() < STILL) {
			return;
		}
		double widest = Math.max(1.0, size()) + 0.5;
		Vec3 motion = way.normalize();
		float damage = !steered ? 0.0F : (float) Math.min(settings.maxDamage, (speed - settings.safeSpeed) * settings.damagePerSpeed);
		DamageSource source = level.damageSources().source(DAMAGE, player);
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, new AABB(before, center).inflate(widest + 0.5), this::canPush)) {
			AABB box = entity.getBoundingBox();
			double along = Mth.clamp(box.getCenter().subtract(before).dot(way) / way.lengthSqr(), 0.0, 1.0);
			if (box.distanceToSqr(before.add(way.scale(along))) > widest * widest) {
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

	/** Something it is made of here, for particles. Air when there is nothing. */
	BlockState material() {
		BlockPos middle = BlockPos.containing(center);
		BlockState state = level.getBlockState(middle);
		return Ground.isOpen(state) ? level.getBlockState(middle.below()) : state;
	}
}

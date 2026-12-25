package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.compat.MovingBlocks;
import dev.g1ee.hearthandheritage.network.GrabMovesPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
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
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * One hold of the World Heart's grab: a center of gravity the player steers by looking around. It drags the
 * blocks within its radius to itself, see {@link Ground#pull}, and carries them along as one mass.
 *
 * <ul>
 * <li>It goes where the player looks. The ray for that passes through everything this grab has put down, and
 *     still lands where the ground was before the center dug it up. Otherwise it would run off down its own hole.
 * <li>With nothing in range to look at, it moves away from them at a steady speed.
 * <li>While they crouch, it comes towards them at a steady speed, whatever they look at.
 * <li>It holds only so many blocks. Past that the ones it has had the longest fall back to the ground.
 * </ul>
 */
final class Grab {
	static final ResourceKey<DamageType> DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE, HearthAndHeritage.id("terrain"));

	/** Blocks pulled in per tick, for each square block of the radius squared. */
	private static final double PULL = 0.75;
	/** The most places it pulls from in one tick. */
	private static final int MAX_PULLS = 8;
	/** Room between the player and the mass when it is as close as it comes. */
	private static final double CLOSEST = 4.0;
	/** How much of the way to a new surface's direction the mass turns in one tick, so that steps do not shake it. */
	private static final double TURN = 0.25;
	/** Less than this is holding the aim still. */
	private static final double STILL = 1.0E-4;
	private static final double PLAYER_ROOM = 0.6;
	/** How long after letting go blocks wait for someone to move out of the way. */
	private static final int SETTLE_TICKS = 40;
	/** How far from the center players still get to see the blocks move. */
	private static final double SEEN_FROM = 256.0;

	/** Places around the center, from the middle outward. The outside is uneven, like a boulder. */
	private static final int[][] MASS_ORDER = massOrder();
	private static final int MASS_REACH = 26;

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
	/** Which way is out of the surface the mass rests against. */
	private Vec3 outward = new Vec3(0.0, 1.0, 0.0);
	private Vec3 lastDirection;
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
		this.center = hit != null ? hit.at() : eye.add(lastDirection.scale(Math.min(settings.maxRange, Math.max(closest(), radius))));
	}

	private static int[][] massOrder() {
		SimplexNoise noise = new SimplexNoise(RandomSource.create(5L));
		List<double[]> places = new ArrayList<>();
		for (int x = -MASS_REACH; x <= MASS_REACH; x++) {
			for (int y = -MASS_REACH; y <= MASS_REACH; y++) {
				for (int z = -MASS_REACH; z <= MASS_REACH; z++) {
					double away = Math.sqrt(x * x + y * y + z * z);
					if (away <= MASS_REACH) {
						places.add(new double[]{x, y, z, away * (1.0 + 0.15 * noise.getValue(x / 6.0, y / 6.0, z / 6.0))});
					}
				}
			}
		}
		places.sort(Comparator.comparingDouble(place -> place[3]));
		return places.stream().map(place -> new int[]{(int) place[0], (int) place[1], (int) place[2]}).toArray(int[][]::new);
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

	/** The radius of what is held. */
	private double size() {
		return Math.cbrt(3.0 * heldBlocks() / (4.0 * Math.PI));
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
		// While the aim is still, it only makes room for what gathers, and that should not hurt anyone.
		push(before, aimMoved || pushed);

		// Once it is full and held still nothing new comes in, or it would never come to rest.
		if (heldBlocks() < maxBlocks() || aimMoved || pushed) {
			gather(before);
		}
		dropOldest();
		shape();
		dropped.removeIf(this::isBehind);
		hollowed.keySet().removeIf(this::isBehind);
		show(false);
	}

	/** Whether the center has moved on from here. */
	private boolean isBehind(long packed) {
		return BlockPos.of(packed).distToCenterSqr(center) > Mth.square(radius + size() + 2.0);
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
		Vec3 end = eye.add(direction.scale(settings.maxRange));
		// The real shapes, so it goes through an open trapdoor or over the low half of a stair.
		BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player) {
			@Override
			public VoxelShape getBlockShape(BlockState state, BlockGetter getter, BlockPos pos) {
				VoxelShape before = hollowed.get(pos.asLong());
				if (before != null) {
					return before;
				}
				return placed.contains(pos.asLong()) ? Shapes.empty() : super.getBlockShape(state, getter, pos);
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

	/** Returns whether it is on its way out or back in, rather than where the player looks. */
	private boolean moveCenter(Vec3 eye, Vec3 direction) {
		double distance = eye.distanceTo(center);
		Vec3 target;
		boolean pushed = false;
		if (player.isShiftKeyDown()) {
			double closer = Math.max(Math.min(distance, closest()), distance - settings.pullSpeed / 20.0);
			pushed = closer < distance - STILL;
			target = eye.add(direction.scale(closer));
		} else {
			Hit hit = look(eye, direction);
			if (hit != null) {
				Vec3 turned = outward.lerp(hit.outward(), TURN);
				outward = turned.lengthSqr() < 1.0E-3 ? hit.outward() : turned.normalize();
				// What is held rests on the spot instead of being buried in it.
				target = hit.at().add(outward.scale(size()));
			} else {
				double further = Math.max(Math.min(distance, settings.maxRange), Math.min(settings.maxRange, distance + settings.pushSpeed / 20.0));
				pushed = further > distance + STILL;
				target = eye.add(direction.scale(further));
			}
		}
		Vec3 way = target.subtract(center);
		double most = settings.followSpeed / 20.0;
		Vec3 next = way.length() > most ? center.add(way.scale(most / way.length())) : target;
		// It stops at the edge of the loaded world.
		if (ground.isLoaded(Mth.floor(next.x), Mth.floor(next.z))) {
			center = next;
		}
		return pushed;
	}

	// --- the blocks -------------------------------------------------------------------------------

	/** Pulls all along the way it moved in this tick, so that nothing is skipped when it is fast. */
	private void gather(Vec3 before) {
		int most = Math.max(1, Math.min(settings.blocksPerTick / 3, (int) Math.max(8.0, PULL * radius * radius)));
		// What does not fit would only fall right off again.
		most = Math.min(most, maxBlocks());
		int pulls = Math.clamp((int) Math.ceil(before.distanceTo(center) / radius), 1, MAX_PULLS);
		for (int i = 1; i <= pulls; i++) {
			ground.pull(before.lerp(center, (double) i / pulls), radius, Math.max(1, most / pulls), hand);
		}
	}

	/** Lets go of the blocks it has had the longest, until it holds no more than it can. */
	private void dropOldest() {
		int excess = Math.min(heldBlocks() - maxBlocks(), settings.blocksPerTick);
		if (excess <= 0) {
			return;
		}
		int[] ages = new int[heldBlocks()];
		int count = 0;
		for (int age : carried.values()) {
			ages[count++] = age;
		}
		for (Ground.Taken block : hand) {
			ages[count++] = block.age();
		}
		Arrays.sort(ages);
		int newest = ages[excess - 1];
		List<Ground.Taken> falling = new ArrayList<>();
		hand.removeIf(block -> block.age() <= newest && falling.add(block));
		LongArrayList places = new LongArrayList();
		carried.long2IntEntrySet().forEach(entry -> {
			if (entry.getIntValue() <= newest) {
				places.add(entry.getLongKey());
			}
		});
		// The lowest first, so they do not land on each other.
		places.sort((a, b) -> Integer.compare(BlockPos.getY(a), BlockPos.getY(b)));
		for (long packed : places) {
			Ground.Taken block = takeBack(packed);
			if (block != null) {
				falling.add(block);
			}
		}
		LongOpenHashSet occupied = occupied();
		for (Ground.Taken block : falling) {
			BlockPos start = block.from().distToCenterSqr(center) <= Mth.square(radius) ? block.from() : BlockPos.containing(center);
			BlockPos to = ground.landing(start, center, size(), occupied);
			if (to == null) {
				hand.add(block); // nothing to land on, like over the void
				continue;
			}
			put(block, to);
			dropped.add(to.asLong());
		}
	}

	private Ground.@Nullable Taken takeBack(long packed) {
		int age = carried.remove(packed);
		placed.remove(packed);
		return ground.takeBack(BlockPos.of(packed), age);
	}

	private void put(Ground.Taken block, BlockPos pos) {
		ground.makeRoom(pos);
		ground.put(pos, block.state(), block.data());
		moves.add(new GrabMovesPayload.Move(block.id(), block.from(), pos, block.state()));
		placed.add(pos.asLong());
	}

	/** Moves what is held to where the center is now. */
	private void shape() {
		LongOpenHashSet occupied = occupied();
		int wanted = heldBlocks();
		BlockPos middle = BlockPos.containing(center);
		LongOpenHashSet shape = new LongOpenHashSet(wanted);
		LongArrayList fill = new LongArrayList();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int[] place : MASS_ORDER) {
			if (shape.size() >= wanted) {
				break;
			}
			long packed = pos.setWithOffset(middle, place[0], place[1], place[2]).asLong();
			if (carried.containsKey(packed) && !occupied.contains(packed)) {
				shape.add(packed);
			} else if (ground.canFill(pos, occupied)) {
				shape.add(packed);
				fill.add(packed);
			}
		}

		// What is now outside goes to the other side, the furthest first.
		LongArrayList behind = new LongArrayList();
		for (long packed : carried.keySet()) {
			if (!shape.contains(packed)) {
				behind.add(packed);
			}
		}
		if (behind.size() > settings.blocksPerTick - hand.size()) {
			behind.sort((a, b) -> Double.compare(BlockPos.of(b).distToCenterSqr(center), BlockPos.of(a).distToCenterSqr(center)));
		}
		for (int i = 0; i < behind.size() && hand.size() < settings.blocksPerTick; i++) {
			Ground.Taken taken = takeBack(behind.getLong(i));
			if (taken != null) {
				hand.add(taken);
			}
		}

		int count = Math.min(Math.min(fill.size(), hand.size()), settings.blocksPerTick);
		LongArrayList positions = new LongArrayList(fill.subList(0, count));
		positions.sort((a, b) -> Integer.compare(BlockPos.getY(b), BlockPos.getY(a)));
		List<Ground.Taken> blocks = new ArrayList<>(hand.subList(0, count));
		hand.subList(0, count).clear();
		blocks.sort(Comparator.comparingInt(Ground.Taken::layer));
		for (int i = 0; i < count; i++) {
			put(blocks.get(i), BlockPos.of(positions.getLong(i)));
			carried.put(positions.getLong(i), blocks.get(i).age());
		}
	}

	/** Blocks someone is standing in. Terrain never closes on them; it fills in once they are out of the way. */
	private LongOpenHashSet occupied() {
		LongOpenHashSet blocks = new LongOpenHashSet();
		AABB area = AABB.ofSize(center, 2.0, 2.0, 2.0).inflate(radius + MASS_REACH).minmax(player.getBoundingBox()).expandTowards(0.0, -settings.maxRange, 0.0);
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

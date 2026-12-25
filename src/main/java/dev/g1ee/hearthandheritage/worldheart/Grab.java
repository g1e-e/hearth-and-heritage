package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.compat.MovingBlocks;
import dev.g1ee.hearthandheritage.network.GrabStepsPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;


/**
 * One hold of the World Heart's grab. The player takes hold of the ground at the spot they look at and stretches it
 * like clay: it stays one connected piece, from where it was grabbed to where they pull it.
 *
 * <ul>
 * <li>The end follows where the player looks, see {@link #moveCenter}, and the ground follows the way it went, so the
 * player draws with it.
 * <li>What is pulled out is a bell when short and gets thinner the longer it is stretched.
 * <li>The blocks for that come from the ground around, which sinks as if it were drawn in. Pushed back, it all returns.
 * </ul>
 */
final class Grab {
	static final ResourceKey<DamageType> DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE, HearthAndHeritage.id("terrain"));

	/** How much of the way to where it should be the end goes in one tick, so that it moves softly. */
	private static final double EASE = 0.5;
	/** Less than this is holding the aim still. */
	private static final double STILL = 1.0E-4;
	/** The share of its length it gets shorter by in a second when pulled back, if that is faster. */
	private static final double LENGTH_PULLED = 0.25;
	private static final double LONGEST = 800.0;
	private static final double MOST_BLOCKS = 60000.0;
	/** How many times the blocks of a single pull it may take to draw. */
	private static final double ROPES = 6.0;
	private static final int MAX_REST = 2;
	private static final long REST_AFTER = 40_000_000L;
	private static final double PLAYER_ROOM = 0.6;
	/** How long after letting go blocks wait for someone to move out of the way. */
	private static final int SETTLE_TICKS = 40;
	/** How far from the center players still get to see the blocks move. */
	private static final double SEEN_FROM = 256.0;

	private final ServerLevel level;
	private final ServerPlayer player;
	private final GrabSettings settings;

	/** In which order the blocks of this tick show up, for the clients. */
	private final LongArrayList stepPlaces = new LongArrayList();
	private final ByteArrayList stepTimes = new ByteArrayList();
	private final Ground ground;

	/** How far the pull reaches. */
	private double radius;
	private Vec3 center;
	/** The ground it took hold of, or null while there is nothing to hold. */
	private @Nullable Clay clay;
	/** The way the end went. The ground is stretched along it. */
	private @Nullable Stroke stroke;
	/** What of it the ground was last shaped to. */
	private int shapedChanges;
	private double shapedRadius;
	/** Ticks to leave the ground as it is. */
	private int rest;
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
		this.ground = new Ground(level, player, LongSet.of(), LongSet.of(), new Long2ObjectOpenHashMap<>());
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
		return clay == null ? 0 : clay.raised();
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

	/** Moves the center to where the player wants it now, dragging blocks along. */
	void tick(Vec3 eye) {
		ground.newTick();
		Vec3 direction = player.getLookAngle();
		boolean aimMoved = direction.distanceToSqr(lastDirection) > STILL * STILL;
		lastDirection = direction;
		Vec3 before = center;
		boolean pushed = moveCenter(eye, direction);
		speed = before.distanceTo(center) * 20.0;
		if (clay == null) {
			return;
		}
		push(before, aimMoved || pushed);
		if (rest > 0) {
			rest--;
		} else {
			shape();
		}
		show();
	}

	/** Called after letting go, until it returns false. */
	boolean settle() {
		finish();
		return false;
	}

	/** Must be called once at the end, or what was covered would be lost. */
	void finish() {
		speed = 0.0;
		if (clay != null) {
			ground.newTick();
			shape();
			clay.finish();
		}
		show();
	}

	private void shape() {
		if (clay != null && stroke != null && (shapedChanges != stroke.changes() || shapedRadius != radius)) {
			long started = System.nanoTime();
			clay.stretch(stroke, radius, maxBlocks(), occupied(), (place, when) -> {
				stepPlaces.add(place);
				stepTimes.add((byte) Mth.clamp((int) (when * 255.0), 0, 255));
			});
			// Big stretches take a while. Then it is done less often.
			rest = Math.min(MAX_REST, (int) ((System.nanoTime() - started) / REST_AFTER));
			shapedChanges = stroke.changes();
			shapedRadius = radius;
		}
	}

	/** Tells everyone near in which order to show what changed. */
	private void show() {
		if (GrabStepsPayload.fits(stepPlaces.size())) {
			GrabStepsPayload payload = new GrabStepsPayload(rest + 1, stepPlaces.toLongArray(), stepTimes.toByteArray());
			for (ServerPlayer other : level.players()) {
				if (other.distanceToSqr(center) < SEEN_FROM * SEEN_FROM) {
					ModNetworking.send(other, payload);
				}
			}
		}
		stepPlaces.clear();
		stepTimes.clear();
	}

	// --- steering ---------------------------------------------------------------------------------

	private record Hit(Vec3 at, Vec3 outward, BlockPos block) {
	}

	/** Where the player is looking, or null when there is nothing solid in range. */
	private @Nullable Hit look(Vec3 eye, Vec3 direction) {
		Vec3 end = eye.add(direction.scale(settings.grabRange));
		// The real shapes, so it goes through an open trapdoor or over the low half of a stair.
		BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
		boolean missed = hit.getType() == HitResult.Type.MISS;
		Vec3 at = missed ? end : MovingBlocks.toWorld(level, hit.getLocation());
		MovingBlocks.Found moving = MovingBlocks.clip(level, eye, at);
		if (moving != null) {
			return new Hit(moving.at(), direction.reverse(), BlockPos.containing(moving.at()));
		}
		if (missed) {
			return null;
		}
		boolean turned = at.distanceToSqr(hit.getLocation()) > 1.0; // part of a structure with its own idea of up
		return new Hit(at, turned ? direction.reverse() : hit.getDirection().getUnitVec3(), hit.getBlockPos());
	}

	/**
	 * It moves away along the aim, very slowly at first and exponentially faster, or back the way it came while the player crouches.
	 * Returns whether it is on its way by itself, rather than with the aim.
	 */
	private boolean moveCenter(Vec3 eye, Vec3 direction) {
		if (clay == null || stroke == null) {
			Hit hit = look(eye, direction);
			center = hit == null ? eye.add(direction.scale(16.0)) : hit.at();
			if (hit != null) {
				stroke = new Stroke(hit.at());
				clay = new Clay(level, ground, hit.at(), hit.block(), hit.outward(), radius, settings.reach);
				startDistance = distance = eye.distanceTo(center);
			}
			return false;
		}
		double before = distance;
		if (player.isShiftKeyDown()) {
			// Back along the way it came.
			stroke.back(Math.max(settings.pullSpeed, stroke.length() * LENGTH_PULLED) / 20.0);
			center = stroke.end();
			startDistance = distance = eye.distanceTo(center);
			// Let go of crouch and it starts out slowly again.
			age = 0;
			return true;
		}
		distance = Math.max(distance, Math.min(settings.reach, startDistance + settings.distance(++age / 20.0)));
		Vec3 next = center.lerp(aboveGround(eye.add(direction.scale(distance))), EASE);
		// It stops at the edge of the loaded world.
		if (ground.isLoaded(Mth.floor(next.x), Mth.floor(next.z))) {
			stroke.moveTo(next, longest());
			center = stroke.length() > longest() - 1.0 ? stroke.end() : next;
		} else {
			distance = before;
		}
		return Math.abs(distance - before) > 0.1;
	}

	/** There are only so many blocks, so at some point it can not be drawn any longer. */
	private double longest() {
		double rope = Math.max(1.0, radius * Clay.ROPE_PER_RADIUS);
		double most = Math.min(LONGEST, MOST_BLOCKS / (Math.PI * rope * rope));
		return Mth.clamp(ROPES * maxBlocks() / (Math.PI * rope * rope), settings.reach * 1.5, Math.max(most, settings.reach * 1.5));
	}

	/** Aimed into the ground, it slides along the surface instead. */
	private Vec3 aboveGround(Vec3 at) {
		BlockPos.MutableBlockPos pos = BlockPos.containing(at).mutable();
		if (!ground.isLoaded(pos.getX(), pos.getZ())) {
			return at;
		}
		int up = 0;
		while (up < settings.reach && clay != null && clay.wasGround(pos)) {
			pos.move(Direction.UP);
			up++;
		}
		return up == 0 ? at : new Vec3(at.x, pos.getY(), at.z);
	}

	// --- the blocks -------------------------------------------------------------------------------

	/** Blocks someone is standing in. Terrain never closes on them; it fills in once they are out of the way. */
	private LongOpenHashSet occupied() {
		LongOpenHashSet blocks = new LongOpenHashSet();
		AABB area = new AABB(center, center).minmax(player.getBoundingBox());
		if (stroke != null) {
			for (Vec3 point : stroke.points()) {
				area = area.minmax(new AABB(point, point));
			}
		}
		area = area.inflate(radius * 2.0 + 8.0);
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

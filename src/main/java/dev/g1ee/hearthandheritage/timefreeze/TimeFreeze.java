package dev.g1ee.hearthandheritage.timefreeze;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Whether time stands still for something. The mixins ask this wherever the game lets time pass: ticks of
 * entities, block entities and blocks on the server, and also animations, particles and sounds on the client.
 */
public final class TimeFreeze {
	/** Filled during mod initialization, by {@code compat}. */
	public static final List<FreezeSupport> SUPPORT = new ArrayList<>();

	private TimeFreeze() {
	}

	public static FrozenBoxes boxes(Level level) {
		return ((FrozenBoxes.Holder) level).hearthAndHeritage$frozenBoxes();
	}

	public static boolean isFrozen(Level level, BlockPos pos) {
		FrozenBoxes boxes = boxes(level);
		if (boxes.isEmpty()) {
			return false;
		}
		for (FreezeBox box : boxes.all().values()) {
			if (box.contains(pos)) {
				return true;
			}
		}
		if (boxes.anchors().contains(pos.asLong())) {
			return true;
		}
		for (FreezeSupport support : SUPPORT) {
			if (support.isFrozen(level, pos, boxes)) {
				return true;
			}
		}
		return false;
	}

	public static boolean isFrozen(Level level, double x, double y, double z) {
		FrozenBoxes boxes = boxes(level);
		if (boxes.isEmpty()) {
			return false;
		}
		for (FreezeBox box : boxes.all().values()) {
			if (box.contains(x, y, z)) {
				return true;
			}
		}
		return !SUPPORT.isEmpty() && isFrozen(level, BlockPos.containing(x, y, z));
	}

	/**
	 * An entity freezes as soon as any part of it is inside, together with everything that rides it or that
	 * it rides. Whoever holds the box is never frozen by it, and neither is what they ride.
	 */
	public static boolean isFrozen(Entity entity) {
		FrozenBoxes boxes = boxes(entity.level());
		if (boxes.isEmpty()) {
			return false;
		}
		Entity root = entity.getRootVehicle();
		List<Entity> stack = new ArrayList<>();
		stack.add(root);
		root.getIndirectPassengers().forEach(stack::add);
		for (Map.Entry<UUID, FreezeBox> entry : boxes.all().entrySet()) {
			UUID owner = boxes.maker(entry.getKey());
			if (stack.stream().anyMatch(part -> part.getUUID().equals(owner))) {
				continue;
			}
			for (Entity part : stack) {
				if (entry.getValue().intersects(part.getBoundingBox())) {
					return true;
				}
			}
		}
		// What lives inside another mod's structure is found by the block it is at.
		for (FreezeSupport support : SUPPORT) {
			if (support.isFrozen(entity.level(), root.blockPosition(), boxes)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Shots can be faster than a box is wide, so one that is about to fly into a box is put right behind the
	 * edge, where it freezes. Unless there is something in front of the box for it to hit.
	 *
	 * @return whether that happened, so that the shot does not fly on this tick
	 */
	public static boolean stopAtEdge(Entity entity) {
		FrozenBoxes boxes = boxes(entity.level());
		if (boxes.isEmpty() || !(entity instanceof Projectile shot)) {
			return false;
		}
		Vec3 way = shot.getDeltaMovement();
		Vec3 from = shot.getBoundingBox().getCenter();
		double first = Double.NaN;
		for (FreezeBox box : boxes.all().values()) {
			double entry = box.entry(from, way);
			first = Double.isNaN(first) || entry < first ? entry : first;
		}
		if (Double.isNaN(first)) {
			return false;
		}
		Vec3 step = way.scale(first).add(way.normalize().scale(0.01));
		Vec3 at = shot.position();
		if (shot.level().clip(new ClipContext(at, at.add(step), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shot)).getType() != HitResult.Type.MISS
				|| ProjectileUtil.getEntityHitResult(shot.level(), shot, at, at.add(step), shot.getBoundingBox().expandTowards(step).inflate(1.0),
				target -> target.canBeHitByProjectile() && target != shot.getOwner() && !isFrozen(target)) != null) {
			return false;
		}
		shot.setOldPosAndRot();
		shot.setPos(at.add(step));
		return true;
	}

	/** Before the level ticks, on both sides. */
	public static void beforeTick(Level level) {
		FrozenBoxes boxes = boxes(level);
		if (!boxes.isEmpty()) {
			boxes.anchors().clear();
			SUPPORT.forEach(support -> support.beforeTick(level, boxes));
		}
	}
}

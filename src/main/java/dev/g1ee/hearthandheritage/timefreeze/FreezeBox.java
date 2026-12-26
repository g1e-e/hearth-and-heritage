package dev.g1ee.hearthandheritage.timefreeze;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A cube in the world, turned any way.
 *
 * @param forward the way whoever made it was looking
 * @param right   to their right, always level
 * @param half    half the length of an edge
 */
public record FreezeBox(Vec3 center, Vec3 forward, Vec3 right, double half) {
	public static final StreamCodec<FriendlyByteBuf, FreezeBox> CODEC = StreamCodec.of((buf, box) -> {
		Vec3.STREAM_CODEC.encode(buf, box.center);
		Vec3.STREAM_CODEC.encode(buf, box.forward);
		Vec3.STREAM_CODEC.encode(buf, box.right);
		buf.writeDouble(box.half);
	}, buf -> new FreezeBox(Vec3.STREAM_CODEC.decode(buf), Vec3.STREAM_CODEC.decode(buf), Vec3.STREAM_CODEC.decode(buf), buf.readDouble()));

	/** A cube squarely in front of a pair of eyes, whose near face is {@code gap} away from them. */
	public static FreezeBox inFrontOf(Vec3 eyes, float xRot, float yRot, double gap, double half) {
		Vec3 forward = Vec3.directionFromRotation(xRot, yRot);
		return new FreezeBox(eyes.add(forward.scale(gap + half)), forward, Vec3.directionFromRotation(0.0F, yRot + 90.0F), half);
	}

	public Vec3 up() {
		return right.cross(forward);
	}

	public FreezeBox moved(Vec3i by) {
		return moved(Vec3.atLowerCornerOf(by));
	}

	public FreezeBox moved(Vec3 by) {
		return new FreezeBox(center.add(by), forward, right, half);
	}

	public boolean contains(double x, double y, double z) {
		double dx = x - center.x;
		double dy = y - center.y;
		double dz = z - center.z;
		Vec3 up = up();
		return Math.abs(dx * forward.x + dy * forward.y + dz * forward.z) <= half
				&& Math.abs(dx * right.x + dy * right.y + dz * right.z) <= half
				&& Math.abs(dx * up.x + dy * up.y + dz * up.z) <= half;
	}

	public boolean contains(Vec3 at) {
		return contains(at.x, at.y, at.z);
	}

	/** Whether the middle of the block is inside. */
	public boolean contains(BlockPos pos) {
		return contains(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
	}

	/** Whether all of a box is inside. */
	public boolean contains(AABB box) {
		Vec3 between = box.getCenter().subtract(center);
		for (Vec3 axis : new Vec3[]{forward, right, up()}) {
			if (Math.abs(between.dot(axis)) + reach(box, axis) > half) {
				return false;
			}
		}
		return true;
	}

	/** The same cube with every side this much closer to the middle. */
	public FreezeBox shrunk(double by) {
		return new FreezeBox(center, forward, right, half - by);
	}

	/** How far the cube reaches from its center along a direction of length 1. */
	public double reach(Vec3 direction) {
		return half * (Math.abs(direction.dot(forward)) + Math.abs(direction.dot(right)) + Math.abs(direction.dot(up())));
	}

	public AABB bounds() {
		double x = reach(new Vec3(1, 0, 0));
		double y = reach(new Vec3(0, 1, 0));
		double z = reach(new Vec3(0, 0, 1));
		return new AABB(center.x - x, center.y - y, center.z - z, center.x + x, center.y + y, center.z + z);
	}

	/** How much of the way from one place to another is left behind on getting in, from 0 to 1. NaN if it does not lead in. */
	public double entry(Vec3 from, Vec3 way) {
		double in = 0;
		double out = 1;
		for (Vec3 axis : new Vec3[]{forward, right, up()}) {
			double start = from.subtract(center).dot(axis);
			double speed = way.dot(axis);
			if (Math.abs(speed) < 1.0E-9) {
				if (Math.abs(start) > half) {
					return Double.NaN;
				}
				continue;
			}
			in = Math.max(in, (-Math.signum(speed) * half - start) / speed);
			out = Math.min(out, (Math.signum(speed) * half - start) / speed);
		}
		return in <= out ? in : Double.NaN;
	}

	/** Whether any part of a box lies inside: true unless some axis separates the two. */
	public boolean intersects(AABB box) {
		// No corner of the cube is further from its center than this.
		if (box.distanceToSqr(center) > 3 * half * half || !bounds().intersects(box)) {
			return false;
		}
		Vec3 between = box.getCenter().subtract(center);
		for (Vec3 axis : new Vec3[]{forward, right, up()}) {
			if (separates(axis, between, box) || separates(new Vec3(0, -axis.z, axis.y), between, box)
					|| separates(new Vec3(axis.z, 0, -axis.x), between, box) || separates(new Vec3(-axis.y, axis.x, 0), between, box)) {
				return false;
			}
		}
		return true;
	}

	private boolean separates(Vec3 axis, Vec3 between, AABB box) {
		return Math.abs(between.dot(axis)) > reach(axis) + reach(box, axis);
	}

	private static double reach(AABB box, Vec3 axis) {
		return (box.getXsize() * Math.abs(axis.x) + box.getYsize() * Math.abs(axis.y) + box.getZsize() * Math.abs(axis.z)) / 2;
	}

	/** The corners: bit 0 is right, bit 1 is up, bit 2 is forward. */
	public Vec3[] corners() {
		Vec3 up = up();
		Vec3[] corners = new Vec3[8];
		for (int i = 0; i < 8; i++) {
			corners[i] = center.add(right.scale((i & 1) == 0 ? -half : half)).add(up.scale((i & 2) == 0 ? -half : half))
					.add(forward.scale((i & 4) == 0 ? -half : half));
		}
		return corners;
	}
}

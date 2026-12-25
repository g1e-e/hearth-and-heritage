package dev.g1ee.hearthandheritage.client.flight;

import dev.g1ee.hearthandheritage.network.FlightPayload;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Which way everything takes after a swap. All of it already has its new place, so this says how far from there
 * it is still seen. The shaders in {@code flight.glsl} work out the same, and both have to change together.
 * Places are measured from {@link #origin}, which keeps the numbers small.
 */
final class Flight {
	private static final double SPREAD = 0.5;

	final FreezeBox box;
	final Vec3i offset;
	final Vec3 origin;
	private final Vec3 toDestination;
	private final FreezeBox near;
	/** How much of the flight is over, from 0 to 1. */
	double time;

	Flight(FlightPayload payload) {
		box = payload.box();
		offset = payload.offset();
		origin = Vec3.atLowerCornerOf(BlockPos.containing(box.center()));
		toDestination = new Vec3(offset.getX(), offset.getY(), offset.getZ());
		near = new FreezeBox(box.center().subtract(origin), box.forward(), box.right(), box.half());
	}

	/** How far something that has its place here now has moved. */
	Vec3 step(Vec3 at) {
		if (box.contains(at.subtract(toDestination))) {
			return toDestination;
		}
		if (!box.contains(at)) {
			return Vec3.ZERO;
		}
		Vec3 from = at.add(toDestination);
		while (box.contains(from)) {
			from = from.add(toDestination);
		}
		return at.subtract(from);
	}

	private static double hash(Vec3 cell, double x, double y, double z) {
		return Mth.frac(cell.x * x + cell.y * y + cell.z * z);
	}

	/** How far from its new place something is seen right now. */
	Vec3 displacement(Vec3 place, Vec3 way) {
		if (way.equals(Vec3.ZERO)) {
			return way;
		}
		Vec3 at = place.subtract(origin);
		Vec3 cell = new Vec3(Math.floor(at.x), Math.floor(at.y), Math.floor(at.z));
		boolean out = way.dot(toDestination) > 0;
		Vec3 inBox = (out ? at.subtract(toDestination) : at).subtract(near.center());
		double front = Mth.clamp(inBox.dot(way.normalize()) / (1.8 * near.half()), -1.0, 1.0);
		double late = SPREAD * (0.6 * (0.5 - 0.5 * front) + 0.4 * hash(cell, 0.1031, 0.3711, 0.6173));
		double t = Mth.clamp((time - late) / (1.0 - SPREAD), 0.0, 1.0);
		double eased = Mth.smoothstep(t);
		double aside = 4.0 * eased * (1.0 - eased);
		double far = way.length();
		Vec3 side = Math.abs(way.x) + Math.abs(way.z) < 0.001 ? new Vec3(1, 0, 0) : new Vec3(-way.z, 0, way.x).normalize();
		Vec3 arc = out ? new Vec3(0, 0.14 * far, 0) : side.scale(0.08 * far).add(0, 0.03 * far, 0);
		double turn = 2 * Math.PI * hash(cell, 0.7549, 0.5698, 0.2183);
		double up = 2 * hash(cell, 0.3247, 0.8191, 0.4656) - 1;
		Vec3 scatter = new Vec3(Math.cos(turn), up, Math.sin(turn)).scale(Math.min(0.07 * far, 2.0));
		return way.scale(eased - 1.0).add(arc.add(scatter).scale(aside));
	}
}

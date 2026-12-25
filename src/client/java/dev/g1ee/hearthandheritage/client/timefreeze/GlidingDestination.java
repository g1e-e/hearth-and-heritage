package dev.g1ee.hearthandheritage.client.timefreeze;

import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import dev.g1ee.hearthandheritage.worldheart.TimeGrab;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Where the destination of a cube is drawn. Blocks can only land on whole blocks, but a cube that jumps from one to
 * the next looks choppy. So it follows the player's aim exactly, and settles on where it would land once they hold still.
 * All times are in ticks.
 */
final class GlidingDestination {
	/** How long it takes to do about two thirds of the way. */
	private static final double SCROLL = 1.5;
	private static final double SETTLE = 2.5;
	/** At this many blocks per tick it does not try to settle at all. */
	private static final double MOVING = 0.1;

	private double last;
	/** Follows the scroll wheel, and the distance follows it in turn, so that every notch starts gently, too. */
	private double pulled;
	private double distance;
	private Vec3 aimedAt;
	/** The same when time last went on. */
	private Vec3 measuredAt;
	private double speed;
	/** From where the player aims to where it is drawn. */
	private Vec3 off;
	private BlockPos landing;

	GlidingDestination(FreezeBox box, Vec3 eyes, Vec3 look, double distance, double now) {
		this.distance = pulled = distance;
		last = now;
		aimedAt = measuredAt = TimeGrab.exactOffset(box, eyes, look, distance);
		landing = TimeGrab.offset(box, eyes, look, distance);
		// It starts out settled.
		off = Vec3.atLowerCornerOf(landing).subtract(aimedAt);
	}

	private static double share(double passed, double time) {
		return 1.0 - Math.exp(-passed / time);
	}

	/** Moves it on to this frame. */
	void update(FreezeBox box, Vec3 eyes, Vec3 look, double distance, double now) {
		double passed = Math.max(0.0, now - last);
		last = Math.max(last, now);
		pulled += (distance - pulled) * share(passed, SCROLL);
		this.distance += (pulled - this.distance) * share(passed, SCROLL);
		aimedAt = TimeGrab.exactOffset(box, eyes, look, this.distance);
		if (passed > 0.0) {
			// Not every frame has news from the mouse, so one frame alone says little.
			speed += (aimedAt.distanceTo(measuredAt) / passed - speed) * share(passed, SETTLE);
			measuredAt = aimedAt;
		}
		landing = TimeGrab.offset(box, eyes, look, this.distance);
		Vec3 settled = Vec3.atLowerCornerOf(landing).subtract(aimedAt).scale(Mth.clamp(1.0 - speed / MOVING, 0.0, 1.0));
		off = off.add(settled.subtract(off).scale(share(passed, SETTLE)));
	}

	/** How far from the cube it is drawn. */
	Vec3 shown() {
		return aimedAt.add(off);
	}

	/** How far everything would go if the player clicked now. */
	BlockPos landing() {
		return landing;
	}
}

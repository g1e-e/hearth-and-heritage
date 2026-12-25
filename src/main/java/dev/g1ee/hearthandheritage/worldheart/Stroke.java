package dev.g1ee.hearthandheritage.worldheart;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * The way the end of a stretch went, from where the ground was taken hold of. What was drawn stays as it is; it only
 * gets longer, or shorter again from its end.
 */
final class Stroke {
	private static final double STEP = 0.6;
	/** Less than this is not worth a new point yet. */
	private static final double LEAST = 0.3;

	private final List<Vec3> points = new ArrayList<>();
	private double length;
	/** Goes up with every change. */
	private int changes;

	Stroke(Vec3 start) {
		points.add(start);
	}

	List<Vec3> points() {
		return points;
	}

	double length() {
		return length;
	}

	int changes() {
		return changes;
	}

	Vec3 end() {
		return points.getLast();
	}

	/** Goes on to here in a soft curve, or as far as it can before it gets too long. */
	void moveTo(Vec3 to, double longest) {
		Vec3 from = end();
		double away = from.distanceTo(to);
		if (away < LEAST) {
			return;
		}
		Vec3 way = to.subtract(from).scale(1.0 / away);
		Vec3 heading = points.size() < 2 ? way : from.subtract(points.get(points.size() - 2)).normalize();
		// The sharper it turns, the less it swings out.
		Vec3 start = heading.scale(away * Math.max(0.0, heading.dot(way)));
		Vec3 stop = way.scale(away);
		int steps = Math.max(1, Mth.ceil(away / STEP));
		for (int i = 1; i <= steps; i++) {
			double t = (double) i / steps;
			double t2 = t * t;
			double t3 = t2 * t;
			Vec3 next = from.scale(2.0 * t3 - 3.0 * t2 + 1.0).add(start.scale(t3 - 2.0 * t2 + t)).add(to.scale(3.0 * t2 - 2.0 * t3)).add(stop.scale(t3 - t2));
			double more = next.distanceTo(end());
			if (length + more > longest) {
				return;
			}
			length += more;
			points.add(next);
			changes++;
		}
	}

	/** Takes this much off its end. */
	void back(double by) {
		while (by > 0.0 && points.size() > 1) {
			Vec3 last = points.removeLast();
			double step = last.distanceTo(end());
			changes++;
			if (step > by) {
				points.add(end().lerp(last, 1.0 - by / step));
				length -= by;
				return;
			}
			by -= step;
			length -= step;
		}
		if (points.size() == 1) {
			length = 0.0;
		}
	}
}

package dev.g1ee.hearthandheritage.worldheart;

import org.jspecify.annotations.Nullable;

/**
 * The {@code worldHeartGrab} part of the config file.
 *
 * <p>How far the terrain has moved out after {@code t} seconds is {@code a * (e^(acceleration * t) - 1)},
 * a true exponential, with {@code a} chosen so that it covers {@code reach} blocks in {@code launchSeconds}.
 */
public final class GrabSettings {
	/** How far from the player the terrain stops, in blocks. */
	public double reach = 128.0;
	/** Seconds of holding until it has moved out by the whole reach. */
	public double launchSeconds = 4.0;
	/** How sharply the speed grows. Higher: slower at the start and more sudden at the end. */
	public double acceleration = 1.865;
	/** How far away the ground can be when it is first grabbed. */
	public double grabRange = 64.0;
	/** How fast it comes back while the player crouches, in blocks per second. */
	public double pullSpeed = 20.0;
	/** The furthest the pull can be scrolled to reach, in blocks. */
	public double maxPullRadius = 32.0;
	/** How many blocks can be stretched out, for each square block of the pull radius squared. */
	public double blocksPerRadiusSquared = 20.0;
	/** Terrain moving slower than this many blocks per second hurts nothing. */
	public double safeSpeed = 10.0;
	/** Damage for each block per second above the safe speed. */
	public double damagePerSpeed = 0.25;
	public double maxDamage = 40.0;
	/** Blocks moved per tick at most. Lower it if big grabs make the game stutter; they then take longer to fill in. */
	public int blocksPerTick = 2000;

	/** Blocks moved out after this many seconds of holding. */
	public double distance(double seconds) {
		return reach * Math.expm1(acceleration * seconds) / Math.expm1(acceleration * launchSeconds);
	}

	/** The most blocks a pull this wide stretches out. */
	public int maxBlocks(double radius) {
		return Math.max(1, (int) Math.round(blocksPerRadiusSquared * radius * radius));
	}

	/** What is wrong with these values, or null. */
	public @Nullable String problem() {
		if (!(reach >= 8.0 && reach <= 512.0)) {
			return "reach must be from 8 to 512";
		}
		if (!(launchSeconds >= 0.5 && launchSeconds <= 60.0)) {
			return "launchSeconds must be from 0.5 to 60";
		}
		if (!(acceleration > 0.0 && acceleration * launchSeconds <= 50.0)) {
			return "acceleration must be above 0, and at most 50 / launchSeconds";
		}
		if (!(grabRange >= 4.0 && grabRange <= reach)) {
			return "grabRange must be from 4 to reach";
		}
		if (!(pullSpeed > 0.0)) {
			return "pullSpeed must be above 0";
		}
		if (!(blocksPerRadiusSquared > 0.0 && blocksPerRadiusSquared <= 40.0)) {
			return "blocksPerRadiusSquared must be above 0 and at most 40";
		}
		if (!(maxPullRadius >= 1.0 && maxPullRadius <= Ground.MAX_RADIUS)) {
			return "maxPullRadius must be from 1 to " + Ground.MAX_RADIUS;
		}
		if (!(safeSpeed >= 0.0 && damagePerSpeed >= 0.0 && maxDamage >= 0.0)) {
			return "safeSpeed, damagePerSpeed and maxDamage must not be negative";
		}
		return blocksPerTick >= 1 ? null : "blocksPerTick must be at least 1";
	}
}

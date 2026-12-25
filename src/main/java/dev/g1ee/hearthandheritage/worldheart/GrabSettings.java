package dev.g1ee.hearthandheritage.worldheart;

import org.jspecify.annotations.Nullable;

/** The {@code worldHeartGrab} part of the config file. */
public final class GrabSettings {
	/** How far away the center of gravity can be, in blocks. Looking at something further away counts as looking at nothing. */
	public double maxRange = 80.0;
	/** How fast it moves away while the player looks at nothing, in blocks per second. */
	public double pushSpeed = 20.0;
	/** How fast it comes closer while they crouch, in blocks per second. */
	public double pullSpeed = 20.0;
	/** The fastest it goes to where they look, in blocks per second. */
	public double followSpeed = 160.0;
	/** The furthest the pull can be scrolled to reach, in blocks. */
	public double maxPullRadius = 32.0;
	/** How many blocks it can hold, for each square block of the pull radius squared. */
	public double blocksPerRadiusSquared = 6.0;
	/** Terrain moving slower than this many blocks per second hurts nothing. */
	public double safeSpeed = 10.0;
	/** Damage for each block per second above the safe speed. */
	public double damagePerSpeed = 0.25;
	public double maxDamage = 40.0;
	/** Blocks moved per tick at most. Lower it if big grabs make the game stutter; they then take longer to catch up. */
	public int blocksPerTick = 1200;

	/** The most blocks a pull this wide holds. */
	public int maxBlocks(double radius) {
		return Math.max(1, (int) Math.round(blocksPerRadiusSquared * radius * radius));
	}

	/** What is wrong with these values, or null. */
	public @Nullable String problem() {
		if (!(maxRange >= 8.0 && maxRange <= 512.0)) {
			return "maxRange must be from 8 to 512";
		}
		if (!(pushSpeed > 0.0 && pullSpeed > 0.0 && followSpeed > 0.0)) {
			return "pushSpeed, pullSpeed and followSpeed must be above 0";
		}
		if (!(maxPullRadius >= 1.0 && maxPullRadius <= Ground.MAX_RADIUS)) {
			return "maxPullRadius must be from 1 to " + Ground.MAX_RADIUS;
		}
		if (!(blocksPerRadiusSquared > 0.0 && blocksPerRadiusSquared <= 20.0)) {
			return "blocksPerRadiusSquared must be above 0 and at most 20";
		}
		if (!(safeSpeed >= 0.0 && damagePerSpeed >= 0.0 && maxDamage >= 0.0)) {
			return "safeSpeed, damagePerSpeed and maxDamage must not be negative";
		}
		return blocksPerTick >= 1 ? null : "blocksPerTick must be at least 1";
	}
}

package dev.g1ee.hearthandheritage.ability;

import net.minecraft.server.level.ServerPlayer;

/**
 * Runs for as long as the ability button is held, and for at least {@link #minTicks()}, so that a tap does
 * something too. The cooldown starts when it ends.
 */
public abstract non-sealed class HeldAbility extends Ability {
	private final int minTicks;

	protected HeldAbility(int cooldownTicks, int minTicks) {
		super(cooldownTicks);
		if (minTicks < 1) {
			throw new IllegalArgumentException("A held ability runs for at least 1 tick");
		}
		this.minTicks = minTicks;
	}

	public int minTicks() {
		return minTicks;
	}

	/** The button was pressed. Returns whether the ability starts. */
	public abstract boolean start(ServerPlayer player);

	/** Called every server tick while it runs, counting from 0. Returns whether it goes on. */
	public abstract boolean tick(ServerPlayer player, int ticks);

	/** Always called once after {@link #start} returned true. */
	public abstract void stop(ServerPlayer player);
}

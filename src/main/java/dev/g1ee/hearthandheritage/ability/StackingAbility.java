package dev.g1ee.hearthandheritage.ability;

import net.minecraft.server.level.ServerPlayer;

/**
 * Pressing the ability button adds one stack of a buff, up to {@link #maxStacks()}. Every press
 * restarts the stack timer; when it runs out the stacks decay, either one at a time or all at once.
 * Subclasses apply the buff in {@link #onStacksChanged} and, if it needs it, {@link #tick}.
 */
public non-sealed class StackingAbility extends Ability {
	public enum Decay {
		/** Lose one stack each time the timer runs out (the timer then restarts). */
		ONE_AT_A_TIME,
		/** Lose every stack when the timer runs out. */
		ALL_AT_ONCE
	}

	private final int maxStacks;
	private final int stackDurationTicks;
	private final Decay decay;

	public StackingAbility(int cooldownTicks, int maxStacks, int stackDurationTicks, Decay decay) {
		super(cooldownTicks);
		if (maxStacks < 1 || stackDurationTicks < 1) {
			throw new IllegalArgumentException("Bad stacking ability " + maxStacks + "/" + stackDurationTicks);
		}
		this.maxStacks = maxStacks;
		this.stackDurationTicks = stackDurationTicks;
		this.decay = decay;
	}

	public int maxStacks() {
		return maxStacks;
	}

	public int stackDurationTicks() {
		return stackDurationTicks;
	}

	public Decay decay() {
		return decay;
	}

	/** Called whenever the stack count changes, including to 0 (also when the heritage changes). */
	public void onStacksChanged(ServerPlayer player, int oldStacks, int newStacks) {
	}

	/** Called every server tick while the player has at least one stack. */
	public void tick(ServerPlayer player, int stacks) {
	}
}

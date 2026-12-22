package dev.g1ee.hearthandheritage.ability;

import net.minecraft.server.level.ServerPlayer;

import java.util.function.Predicate;

/** Pressing the ability button runs it once; then it goes on cooldown. */
public non-sealed class InstantAbility extends Ability {
	private final Predicate<ServerPlayer> activation;

	/**
	 * @param activation runs the ability; returns false when it could not fire (no target and so on),
	 *                   in which case no cooldown starts
	 */
	public InstantAbility(int cooldownTicks, Predicate<ServerPlayer> activation) {
		super(cooldownTicks);
		this.activation = activation;
	}

	/** Runs the ability. Returns whether it fired. */
	public boolean activate(ServerPlayer player) {
		return activation.test(player);
	}
}

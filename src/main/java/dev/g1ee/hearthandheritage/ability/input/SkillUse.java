package dev.g1ee.hearthandheritage.ability.input;

import net.minecraft.server.level.ServerPlayer;

/**
 * One firing of a binding, on the server.
 *
 * @param heldTicks  ticks the button has been held: 0 for a tap and for the first firing of a hold,
 *                   the (capped) charge time for a charge
 * @param chargeTicks for a charge, its {@code maxTicks}, so {@link #chargeFraction()} works; otherwise 0
 */
public record SkillUse(ServerPlayer player, int heldTicks, int chargeTicks) {
	/** For a charge, how full it was, from 0 to 1. Always 1 for taps and holds. */
	public float chargeFraction() {
		return chargeTicks <= 0 ? 1.0F : Math.min(1.0F, (float) heldTicks / chargeTicks);
	}
}

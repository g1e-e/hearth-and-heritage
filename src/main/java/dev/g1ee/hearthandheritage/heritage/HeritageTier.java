package dev.g1ee.hearthandheritage.heritage;

import net.minecraft.network.chat.Component;

/**
 * Heritage tiers. Tier 5 is the lowest and Tier 1 the highest; Ascended sits above Tier 1.
 * Evolving a heritage always moves it up exactly one tier.
 */
public enum HeritageTier {
	TIER_5(5),
	TIER_4(4),
	TIER_3(3),
	TIER_2(2),
	TIER_1(1),
	ASCENDED(0);

	private final int number;

	HeritageTier(int number) {
		this.number = number;
	}

	public boolean isAscended() {
		return this == ASCENDED;
	}

	/** Bracketed label, e.g. "[Tier 4]" or "[Ascended]". */
	public Component displayName() {
		if (isAscended()) {
			return Component.translatable("heritage.hearth_and_heritage.tier.ascended");
		}
		return Component.translatable("heritage.hearth_and_heritage.tier", number);
	}
}

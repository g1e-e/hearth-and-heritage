package dev.g1ee.hearthandheritage.heritage;

import net.minecraft.network.chat.Component;

import java.util.Optional;

/**
 * Heritage tiers. Tier 5 is the lowest and Tier 1 the highest; Ascended sits above Tier 1.
 * Evolving a heritage always moves it up exactly one tier (see {@link #next()}).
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

	/** Tier number (5..1), or 0 for Ascended. */
	public int number() {
		return number;
	}

	public boolean isAscended() {
		return this == ASCENDED;
	}

	/** The tier one step higher, or empty for Ascended. */
	public Optional<HeritageTier> next() {
		int i = ordinal() + 1;
		return i < values().length ? Optional.of(values()[i]) : Optional.empty();
	}

	/** Bracketed label, e.g. "[Tier 4]" or "[Ascended]". */
	public Component displayName() {
		if (isAscended()) {
			return Component.translatable("heritage.hearth_and_heritage.tier.ascended");
		}
		return Component.translatable("heritage.hearth_and_heritage.tier", number);
	}
}

package dev.g1ee.hearthandheritage.heritage;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * A heritage definition. Per-player data (which heritage a player has, and its tier) lives in the
 * server-side heritage attachment; this record only describes the heritage itself.
 *
 * @param id     registry id, also used for the translation key {@code heritage.<namespace>.<path>}
 * @param unique true when only one specific player can ever hold this heritage
 */
public record Heritage(Identifier id, boolean unique) {
	public String translationKey() {
		return this.id.toLanguageKey("heritage");
	}

	public Component displayName() {
		return Component.translatable(this.translationKey());
	}
}

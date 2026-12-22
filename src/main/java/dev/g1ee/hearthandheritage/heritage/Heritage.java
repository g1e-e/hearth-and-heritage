package dev.g1ee.hearthandheritage.heritage;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.Optional;

/**
 * A heritage definition. Per-player data (which heritage a player holds) lives in the heritage
 * attachments of {@link HeritageServer}; this record only describes the heritage itself.
 *
 * @param id      registry id, also used for the translation key {@code heritage.<namespace>.<path>}
 * @param unique  true when only configured players can ever hold this heritage
 * @param ability the ability the ability button uses while this heritage is active, if any
 */
public record Heritage(Identifier id, boolean unique, Optional<Identifier> ability) {
	public String translationKey() {
		return this.id.toLanguageKey("heritage");
	}

	public Component displayName() {
		return Component.translatable(this.translationKey());
	}
}

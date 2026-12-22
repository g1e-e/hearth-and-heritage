package dev.g1ee.hearthandheritage.ability;

import org.jspecify.annotations.Nullable;
import net.minecraft.resources.Identifier;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Every ability, by id. Register during mod initialization on both sides (the client needs awakening
 * skills to decide which clicks to take over), then point a heritage at the id. No heritage has
 * abilities yet.
 */
public final class Abilities {
	private static final Map<Identifier, Ability> BY_ID = new LinkedHashMap<>();

	private Abilities() {
	}

	public static synchronized <T extends Ability> T register(Identifier id, T ability) {
		if (BY_ID.putIfAbsent(id, ability) != null) {
			throw new IllegalStateException("Duplicate ability " + id);
		}
		ability.bind(id);
		return ability;
	}

	public static @Nullable Ability get(@Nullable Identifier id) {
		return id == null ? null : BY_ID.get(id);
	}

	public static Collection<Ability> all() {
		return Collections.unmodifiableCollection(BY_ID.values());
	}
}

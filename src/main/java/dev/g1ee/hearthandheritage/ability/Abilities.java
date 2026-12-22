package dev.g1ee.hearthandheritage.ability;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.fabricmc.fabric.api.event.registry.FabricRegistryBuilder;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import org.jspecify.annotations.Nullable;

/**
 * The ability registry. Register with {@code Registry.register(Abilities.REGISTRY, id, ability)} during
 * mod initialization, on both sides, and point a heritage at the id. No heritage has abilities yet.
 */
public final class Abilities {
	public static final ResourceKey<Registry<Ability>> REGISTRY_KEY = ResourceKey.createRegistryKey(HearthAndHeritage.id("ability"));
	public static final Registry<Ability> REGISTRY = FabricRegistryBuilder.create(REGISTRY_KEY).buildAndRegister();

	private Abilities() {
	}

	/** Forces class loading so the registry exists before anything registers into it. */
	public static void init() {
	}

	public static <T extends Ability> T register(Identifier id, T ability) {
		return Registry.register(REGISTRY, id, ability);
	}

	public static @Nullable Ability get(@Nullable Identifier id) {
		return id == null ? null : REGISTRY.getValue(id);
	}
}

package dev.g1ee.hearthandheritage.platform;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/**
 * Vanilla registry entries (NeoForge registers them in its RegisterEvent; the objects themselves stay
 * plain static fields where they were).
 */
public final class ModRegistries {
	private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, HearthAndHeritage.MOD_ID);
	private static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, HearthAndHeritage.MOD_ID);

	private ModRegistries() {
	}

	public static void sound(String name, Supplier<SoundEvent> sound) {
		SOUNDS.register(name, sound);
	}

	public static void component(String name, Supplier<DataComponentType<?>> component) {
		COMPONENTS.register(name, component);
	}

	public static void register(IEventBus modBus) {
		SOUNDS.register(modBus);
		COMPONENTS.register(modBus);
	}
}

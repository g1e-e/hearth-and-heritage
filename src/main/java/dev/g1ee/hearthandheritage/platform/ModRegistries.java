package dev.g1ee.hearthandheritage.platform;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;

import java.util.function.Supplier;

/** Vanilla registry entries, registered directly during mod initialization (the objects stay plain static fields where they were). */
public final class ModRegistries {
	private ModRegistries() {
	}

	public static void sound(String name, Supplier<SoundEvent> sound) {
		Registry.register(BuiltInRegistries.SOUND_EVENT, HearthAndHeritage.id(name), sound.get());
	}

	public static void component(String name, Supplier<DataComponentType<?>> component) {
		Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, HearthAndHeritage.id(name), component.get());
	}
}

package dev.g1ee.hearthandheritage.ability;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * An ability a heritage puts on the ability button. There are three kinds:
 * <ul>
 *   <li>{@link InstantAbility}: pressing the button runs it once.</li>
 *   <li>{@link StackingAbility}: pressing adds a stack of a buff, up to a maximum.</li>
 *   <li>{@link AwakeningAbility}: pressing toggles an awakening that grants its own skills, picked on
 *       the vertical hotbar and fired with clicks.</li>
 * </ul>
 * Register abilities in {@link Abilities#REGISTRY}; the id comes from the registry.
 */
public abstract sealed class Ability permits InstantAbility, StackingAbility, AwakeningAbility {
	private final int cooldownTicks;

	protected Ability(int cooldownTicks) {
		if (cooldownTicks < 0) {
			throw new IllegalArgumentException("Negative cooldown");
		}
		this.cooldownTicks = cooldownTicks;
	}

	/** Ticks before the button works again (for an awakening: counted from when it ends). */
	public int cooldownTicks() {
		return cooldownTicks;
	}

	public final Identifier id() {
		Identifier id = Abilities.REGISTRY.getKey(this);
		if (id == null) {
			throw new IllegalStateException("Ability is not registered: " + this.getClass().getName());
		}
		return id;
	}

	public Component displayName() {
		return Component.translatable(id().toLanguageKey("ability"));
	}
}

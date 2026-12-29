package dev.g1ee.hearthandheritage.ability;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * An ability a heritage puts on the ability button. There are four kinds:
 * <ul>
 *   <li>{@link InstantAbility}: pressing the button runs it once.</li>
 *   <li>{@link HeldAbility}: runs for as long as the button is held.</li>
 *   <li>{@link StackingAbility}: pressing adds a stack of a buff, up to a maximum.</li>
 *   <li>{@link AwakeningAbility}: pressing toggles an awakening that grants its own skills, picked on
 *       the vertical hotbar and fired with clicks.</li>
 * </ul>
 * Register abilities with {@link Abilities#register}, which gives them their id.
 */
public abstract sealed class Ability permits InstantAbility, HeldAbility, StackingAbility, AwakeningAbility {
	private final int cooldownTicks;
	private @Nullable Identifier id;

	protected Ability(int cooldownTicks) {
		if (cooldownTicks < 0) {
			throw new IllegalArgumentException("Negative cooldown");
		}
		this.cooldownTicks = cooldownTicks;
	}

	/** Ticks before the button works again (for an awakening or a held ability: counted from when it ends). */
	public int cooldownTicks() {
		return cooldownTicks;
	}

	public final Identifier id() {
		if (id == null) {
			throw new IllegalStateException("Ability is not registered: " + this.getClass().getName());
		}
		return id;
	}

	final void bind(Identifier id) {
		if (this.id != null) {
			throw new IllegalStateException("Ability registered twice: " + this.id + " and " + id);
		}
		this.id = id;
	}

	public Component displayName() {
		return Component.translatable(id().toLanguageKey("ability"));
	}
}

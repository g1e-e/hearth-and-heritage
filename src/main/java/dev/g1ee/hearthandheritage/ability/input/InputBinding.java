package dev.g1ee.hearthandheritage.ability.input;

import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A button, the conditions that must all hold when it is pressed, how it fires, and what it does.
 * Build them with {@link #on}:
 *
 * <pre>{@code
 * InputBinding.on(InputButton.ATTACK).when(InputConditions.MIDAIR, InputConditions.SNEAKING).tap(use -> slam(use.player()))
 * InputBinding.on(InputButton.USE).charge(10, 60, use -> beam(use.player(), use.chargeFraction()))
 * }</pre>
 */
public record InputBinding(InputButton button, Set<InputCondition> conditions, InputTrigger trigger, Consumer<SkillUse> action,
		Optional<Cooldown> cooldown) {
	/** A cooldown of the binding's own, so it does not share its skill's. */
	public record Cooldown(Identifier id, int ticks) {
		public Cooldown {
			if (ticks < 0) {
				throw new IllegalArgumentException("Negative cooldown " + id);
			}
		}
	}

	public InputBinding {
		conditions = Set.copyOf(conditions);
	}

	/** How specific the binding is: more conditions win over fewer when several match. */
	public int specificity() {
		return conditions.size();
	}

	public boolean matches(InputButton pressed, InputContext context) {
		if (pressed != button) {
			return false;
		}
		for (InputCondition condition : conditions) {
			if (!condition.test(context)) {
				return false;
			}
		}
		return true;
	}

	public static Builder on(InputButton button) {
		return new Builder(button);
	}

	public static final class Builder {
		private final InputButton button;
		private Set<InputCondition> conditions = Set.of();
		private Optional<Cooldown> cooldown = Optional.empty();

		private Builder(InputButton button) {
			this.button = button;
		}

		public Builder when(InputCondition... conditions) {
			this.conditions = Set.copyOf(List.of(conditions));
			return this;
		}

		/** Gives this binding its own cooldown. Bindings with the same id share it. */
		public Builder cooldown(Identifier id, int ticks) {
			this.cooldown = Optional.of(new Cooldown(id, ticks));
			return this;
		}

		public InputBinding tap(Consumer<SkillUse> action) {
			return new InputBinding(button, conditions, new InputTrigger.Tap(), action, cooldown);
		}

		public InputBinding hold(int intervalTicks, int maxTicks, Consumer<SkillUse> action) {
			return new InputBinding(button, conditions, new InputTrigger.Hold(intervalTicks, maxTicks), action, cooldown);
		}

		public InputBinding channel(HeldAction action) {
			return new InputBinding(button, conditions, new InputTrigger.Channel(action), use -> { }, cooldown);
		}

		public InputBinding charge(int minTicks, int maxTicks, Consumer<SkillUse> action) {
			return new InputBinding(button, conditions, new InputTrigger.Charge(minTicks, maxTicks), action, cooldown);
		}
	}
}

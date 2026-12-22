package dev.g1ee.hearthandheritage.ability.input;

import net.minecraft.resources.Identifier;

import java.util.function.Predicate;

/**
 * One reusable condition a binding can require, such as "midair" or "crouching". Create new ones
 * with {@link InputConditions#register}; bindings combine any number of them.
 */
public record InputCondition(Identifier id, Predicate<InputContext> test) {
	public boolean test(InputContext context) {
		return this.test.test(context);
	}

	@Override
	public String toString() {
		return this.id.toString();
	}
}

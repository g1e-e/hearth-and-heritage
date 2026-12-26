package dev.g1ee.hearthandheritage.ability.input;

/** Something a binding can require, such as "midair" or "crouching". Bindings combine any number of them. */
@FunctionalInterface
public interface InputCondition {
	boolean test(InputContext context);
}

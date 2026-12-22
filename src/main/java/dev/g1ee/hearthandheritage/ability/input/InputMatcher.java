package dev.g1ee.hearthandheritage.ability.input;

import java.util.List;
import java.util.Optional;

/** Picks the binding a press fires. The same code runs on the client (to decide whether to take over the click) and on the server. */
public final class InputMatcher {
	private InputMatcher() {
	}

	/**
	 * The most specific binding for this button whose conditions all hold; among equally specific
	 * ones, the first declared. Empty when nothing matches, in which case the click is left to vanilla.
	 */
	public static Optional<InputBinding> match(List<InputBinding> bindings, InputButton button, InputContext context) {
		InputBinding best = null;
		for (InputBinding binding : bindings) {
			if (binding.matches(button, context) && (best == null || binding.specificity() > best.specificity())) {
				best = binding;
			}
		}
		return Optional.ofNullable(best);
	}
}

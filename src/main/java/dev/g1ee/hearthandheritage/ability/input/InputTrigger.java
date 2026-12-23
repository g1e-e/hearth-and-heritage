package dev.g1ee.hearthandheritage.ability.input;

/** When a binding fires once its button is pressed. */
public sealed interface InputTrigger {
	/** Fires once, on press. */
	record Tap() implements InputTrigger {
	}

	/**
	 * Fires on press and then every {@code intervalTicks} while the button stays held, for at most
	 * {@code maxTicks} (0 = until released).
	 */
	record Hold(int intervalTicks, int maxTicks) implements InputTrigger {
		public Hold {
			if (intervalTicks < 1 || maxTicks < 0) {
				throw new IllegalArgumentException("Bad hold trigger " + intervalTicks + "/" + maxTicks);
			}
		}
	}

	/** Runs a {@link HeldAction} from press to release, with the scroll wheel going to it meanwhile. */
	record Channel(HeldAction action) implements InputTrigger {
	}

	/**
	 * Charges while held and fires on release, with the time held capped at {@code maxTicks}.
	 * A release before {@code minTicks} fires nothing.
	 */
	record Charge(int minTicks, int maxTicks) implements InputTrigger {
		public Charge {
			if (minTicks < 0 || maxTicks < minTicks || maxTicks < 1) {
				throw new IllegalArgumentException("Bad charge trigger " + minTicks + "/" + maxTicks);
			}
		}
	}
}

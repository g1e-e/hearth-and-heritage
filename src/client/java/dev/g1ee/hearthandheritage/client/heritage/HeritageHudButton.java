package dev.g1ee.hearthandheritage.client.heritage;

import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;

/**
 * One extra button shown on the heritage panel, for a heritage that has a toggleable ability
 * or otherwise needs a button. A heritage can supply zero or more of these.
 *
 * @param label       text on the button
 * @param tooltip     optional hover tooltip
 * @param toggleState for toggleable abilities, reports whether it is on (shown as "Label: ON/OFF"); null for a plain action button
 * @param onPress     what happens when the button is pressed (e.g. send a toggle packet to the server)
 */
public record HeritageHudButton(Component label, @Nullable Component tooltip, @Nullable BooleanSupplier toggleState, Runnable onPress) {
	public static HeritageHudButton action(Component label, @Nullable Component tooltip, Runnable onPress) {
		return new HeritageHudButton(label, tooltip, null, onPress);
	}

	public static HeritageHudButton toggle(Component label, @Nullable Component tooltip, BooleanSupplier state, Runnable onPress) {
		return new HeritageHudButton(label, tooltip, state, onPress);
	}

	public boolean isToggle() {
		return toggleState != null;
	}
}

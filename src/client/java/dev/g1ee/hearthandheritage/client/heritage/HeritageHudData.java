package dev.g1ee.hearthandheritage.client.heritage;

import dev.g1ee.hearthandheritage.heritage.HeritageTier;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * What the heritage panel shows for the local player's current heritage.
 *
 * @param tier     the tier, or null when it is not known (the panel then shows the empty tier text)
 * @param artifactSlots whether to show the artifact slots and attunement between the text and the buttons
 * @param subtitle optional extra line under the tier (used to show "Operator [Ascended]" while an
 *                 operator is using a chosen heritage), or null
 */
public record HeritageHudData(Component name, @Nullable HeritageTier tier, @Nullable Component subtitle, List<HeritageHudButton> buttons,
		boolean artifactSlots) {
	public HeritageHudData {
		buttons = List.copyOf(buttons);
	}

	public HeritageHudData(Component name, @Nullable HeritageTier tier, List<HeritageHudButton> buttons) {
		this(name, tier, null, buttons);
	}

	public HeritageHudData(Component name, @Nullable HeritageTier tier, @Nullable Component subtitle, List<HeritageHudButton> buttons) {
		this(name, tier, subtitle, buttons, false);
	}
}

package dev.g1ee.hearthandheritage.client.heritage;

import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** A button on the heritage panel. A heritage can have any number of them. */
public record HeritageHudButton(Component label, @Nullable Component tooltip, Runnable onPress) {
}

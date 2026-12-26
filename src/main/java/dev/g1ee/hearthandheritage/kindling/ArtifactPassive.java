package dev.g1ee.hearthandheritage.kindling;

import net.minecraft.server.level.ServerPlayer;

/**
 * An effect an artifact gives without a click. For an equipped artifact it runs only while awakened
 * with that artifact's slot selected; for the attuned artifact it runs at all times.
 *
 * <p>{@link #start} and {@link #stop} always come in pairs (death, logout and losing the heritage all
 * stop it), so use them for anything that has to be undone. Attribute modifiers should be transient.
 */
public interface ArtifactPassive {
	default void start(ServerPlayer player) {
	}

	default void stop(ServerPlayer player) {
	}

	/** Called every server tick between {@link #start} and {@link #stop}. */
	default void tick(ServerPlayer player) {
	}

	/** Whether the player can eat without being hungry. Asked on both sides. */
	default boolean canAlwaysEat() {
		return false;
	}
}

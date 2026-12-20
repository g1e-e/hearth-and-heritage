package dev.g1ee.hearthandheritage.client.heritage;

import org.jspecify.annotations.Nullable;

/**
 * Client-side holder for what the heritage panel displays. There is no heritage system yet, so this
 * stays empty (null) and the panel shows its empty state. The future heritage sync code should call
 * {@link #set(HeritageHudData)} when the player's heritage, tier or ability buttons change, and
 * {@link #clear()} when they have none.
 */
public final class ClientHeritageHud {
	private static @Nullable HeritageHudData current;
	private static int version;
	/** Whether the panel is toggled open. Kept for the game session, like an open recipe book. */
	private static boolean panelOpen;

	private ClientHeritageHud() {
	}

	public static @Nullable HeritageHudData get() {
		return current;
	}

	public static void set(@Nullable HeritageHudData data) {
		current = data;
		version++;
	}

	public static void clear() {
		set(null);
	}

	/** Bumped on every {@link #set}; the panel rebuilds its buttons when this changes. */
	public static int version() {
		return version;
	}

	public static boolean isPanelOpen() {
		return panelOpen;
	}

	public static void setPanelOpen(boolean open) {
		panelOpen = open;
	}
}

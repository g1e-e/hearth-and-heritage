package dev.g1ee.hearthandheritage.ability.input;

import net.minecraft.server.level.ServerPlayer;

/** What a channelled binding does from press to release, on the server. Bind it with {@link InputBinding.Builder#channel}. */
public interface HeldAction {
	/** The button was pressed. Returns false when it cannot start, which leaves nothing held. */
	boolean start(ServerPlayer player);

	/** Every server tick after the press. Returns false to end it early. */
	boolean tick(ServerPlayer player, int heldTicks);

	/** The player scrolled while holding: up is 1, down is -1. Scrolling does not change the selected slot meanwhile. */
	void scroll(ServerPlayer player, int direction);

	/** It ended, however that happened: let go, {@link #tick} said so, died, changed slot, logged out. Called once per start. */
	void end(ServerPlayer player);
}

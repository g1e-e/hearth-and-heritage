package dev.g1ee.hearthandheritage.ability.input;

import net.minecraft.server.level.ServerPlayer;

/** What a channelled binding does from press to release, on the server. Bind it with {@link InputBinding.Builder#channel}. */
public interface HeldAction {
	/** The button was pressed. Returns false when it cannot start, which leaves nothing held. */
	boolean start(ServerPlayer player);

	/** Every server tick after the press. Returns false to end it early. */
	boolean tick(ServerPlayer player, int heldTicks);

	/**
	 * It ended. Called once per start.
	 *
	 * @param released whether the player let go, rather than dying, changing slot, logging out and so on
	 */
	void end(ServerPlayer player, boolean released);
}

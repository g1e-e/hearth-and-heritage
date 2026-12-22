package dev.g1ee.hearthandheritage.ability.input;

import net.minecraft.world.entity.player.Player;

/**
 * What an input condition can look at: the player (the server's copy on the server, the local
 * player on the client) and the client-only key states.
 *
 * @param clientKeys bit set of {@link ClientKey}
 */
public record InputContext(Player player, int clientKeys) {
	public boolean isDown(ClientKey key) {
		return key.in(clientKeys);
	}
}

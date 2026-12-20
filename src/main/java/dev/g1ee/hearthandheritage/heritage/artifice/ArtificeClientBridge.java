package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Client-side mirror of the local owner's Artifice state, implemented by the client module and
 * registered once at client start. It only holds what the server synced to the local player;
 * the server stays authoritative, so changing the mirror cannot change the real Artifice slots.
 */
public interface ArtificeClientBridge {
	/** True when {@code player} is the local player and the server says they hold Artifice. */
	boolean isLocalArtifice(Player player);

	boolean active();

	int selected();

	/** Mirror stack (live). */
	ItemStack stack(int slot);

	void setStack(int slot, ItemStack stack);

	/** Whether the Artifice menu slots should currently be visible/clickable for {@code player}. */
	boolean slotsVisible(Player player);

	/** A copy of one of the local player's orbiting ITEMS (payment for Artifice consumables), or EMPTY when there is none. */
	ItemStack peekItemOrbiter();
}

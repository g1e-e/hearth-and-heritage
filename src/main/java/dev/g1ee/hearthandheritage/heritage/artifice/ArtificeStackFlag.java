package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/**
 * Implemented on {@code ItemStack} by {@code ItemStackMixin}: the player whose Artifice action is
 * using this exact stack object (the frame's working stack or the in-use stack), or null. While it
 * is set, count reductions are paid by the owner's selected vanilla hotbar item and durability loss
 * is ignored (see {@link Artifice#redirectCount}). Only Artifice can set it (it holds the key).
 */
public interface ArtificeStackFlag {
	@Nullable Player hh$artificeOwner();

	void hh$setArtificeOwner(Object key, @Nullable Player owner);
}

package dev.g1ee.hearthandheritage.heritage.artifice;

import org.jspecify.annotations.Nullable;

import java.util.UUID;

/** Implemented by {@code AbstractArrowMixin}: legacy Artifice slot (and owner) a thrown weapon came from, and its display item. */
public interface ArtificeThrown {
	int hh$vaultSlot();

	@Nullable UUID hh$vaultOwner();

	/** Whether it flies back to its owner (Loyalty-style enchantment effect on the pickup stack). */
	boolean hh$returnsToOwner();

	/** The item clients render this projectile as (a vanilla item fired or thrown via Artifice), or EMPTY. */
	net.minecraft.world.item.ItemStack hh$displayItem();
}

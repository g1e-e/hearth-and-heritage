package dev.g1ee.hearthandheritage.heritage.artifice;

import net.neoforged.neoforge.common.util.FakePlayer;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * Who may hold Artifice as their own heritage. Artifice is a unique heritage: exactly one
 * Minecraft account (g1ee_, {@link #OWNER_UUID}) owns it. Operators can still choose Artifice
 * in the heritage panel; that path is handled separately and does not make them the owner.
 */
final class ArtificeOwnership {
	static final UUID OWNER_UUID = UUID.fromString("0aee8800-bc21-4eea-81f5-f188daf537ef");

	private ArtificeOwnership() {
	}

	static boolean isOwner(@Nullable Player player) {
		if (player == null || player instanceof FakePlayer) {
			return false;
		}
		return OWNER_UUID.equals(player.getUUID());
	}
}

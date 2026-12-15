package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * GameTest-only Artifice owner grants. Production {@link ArtificeOwnership} has no test or dev
 * override: a test mixin consults this set so tests can exercise the unique-owner path without
 * putting that hook in production code.
 */
public final class ArtificeTestHooks {
	private static final Set<UUID> TEST_OWNERS = ConcurrentHashMap.newKeySet();

	private ArtificeTestHooks() {
	}

	public static void grantForTest(ServerPlayer player) {
		TEST_OWNERS.add(player.getUUID());
		ArtificeServer.assign(player);
	}

	public static void revokeTestOwner(ServerPlayer player) {
		TEST_OWNERS.remove(player.getUUID());
	}

	public static boolean isTestOwner(@Nullable Player player) {
		return player != null && TEST_OWNERS.contains(player.getUUID());
	}
}

package dev.g1ee.hearthandheritage.test;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

final class TestHelpers {
	private TestHelpers() {
	}

	static void check(GameTestHelper helper, boolean condition, String message) {
		if (!condition) {
			throw helper.assertionException(Component.literal(message));
		}
	}

	@SuppressWarnings("removal")
	static ServerPlayer player(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		Vec3 pos = helper.absoluteVec(new Vec3(1.5, 1.0, 1.5));
		player.teleportTo(pos.x, pos.y, pos.z);
		player.setGameMode(GameType.SURVIVAL);
		return player;
	}

	static void remove(GameTestHelper helper, ServerPlayer player) {
		var players = helper.getLevel().getServer().getPlayerList();
		if (players.isOp(player.nameAndId())) {
			players.deop(player.nameAndId());
		}
		players.remove(player);
	}
}

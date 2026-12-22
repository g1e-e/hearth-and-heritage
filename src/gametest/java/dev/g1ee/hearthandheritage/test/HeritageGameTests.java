package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.config.HearthConfig;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static dev.g1ee.hearthandheritage.test.TestHelpers.check;
import static dev.g1ee.hearthandheritage.test.TestHelpers.player;
import static dev.g1ee.hearthandheritage.test.TestHelpers.remove;

/** Heritage assignment: the empty basic pool, Operator, the operator's pick, and config-based Artifice owners. */
public final class HeritageGameTests {
	private static void op(GameTestHelper helper, ServerPlayer player, LevelBasedPermissionSet level) {
		helper.getLevel().getServer().getPlayerList().op(player.nameAndId(), Optional.of(level), Optional.empty());
	}

	private static void deop(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().getServer().getPlayerList().deop(player.nameAndId());
	}

	private static boolean is(Identifier a, Identifier b) {
		return Objects.equals(a, b);
	}

	@GameTest
	public void firstJoinWithEmptyPoolGivesNothing(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		try {
			HeritageServer.joinForTest(player);
			check(helper, Heritages.basicPool().isEmpty(), "basic pool is not empty");
			check(helper, HeritageServer.heritage(player) == null, "got a heritage from an empty pool");
			helper.succeed();
		} finally {
			remove(helper, player);
		}
	}

	@GameTest
	public void opGetsOperatorAndDeopLosesIt(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		try {
			HeritageServer.joinForTest(player);
			op(helper, player, LevelBasedPermissionSet.MODERATOR);
			check(helper, HeritageServer.heritage(player) == null, "a level-1 op counted as Operator");
			op(helper, player, LevelBasedPermissionSet.GAMEMASTER);
			check(helper, is(HeritageServer.heritage(player), Heritages.OPERATOR.id()), "op did not give Operator");
			check(helper, Heritages.OPERATOR_TIER.equals(HeritageServer.tier(player)), "Operator is not Ascended");
			deop(helper, player);
			check(helper, HeritageServer.heritage(player) == null, "deop kept Operator");
			helper.succeed();
		} finally {
			remove(helper, player);
		}
	}

	@GameTest
	public void operatorPicksAHeritage(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		try {
			HeritageServer.joinForTest(player);
			op(helper, player, LevelBasedPermissionSet.GAMEMASTER);
			HeritageServer.chooseForTest(player, Heritages.ARTIFICE.id());
			check(helper, HeritageServer.activeHeritage(player) == Heritages.ARTIFICE, "pick not applied");
			HeritageServer.chooseForTest(player, Heritages.OPERATOR.id());
			check(helper, HeritageServer.activeHeritage(player) == Heritages.ARTIFICE, "Operator itself was pickable");
			HeritageServer.chooseForTest(player, Identifier.fromNamespaceAndPath("nope", "nope"));
			check(helper, HeritageServer.activeHeritage(player) == Heritages.ARTIFICE, "an unknown heritage was pickable");
			HeritageServer.chooseForTest(player, null);
			check(helper, HeritageServer.activeHeritage(player) == null, "going back to the chooser kept the pick");
			HeritageServer.chooseForTest(player, Heritages.ARTIFICE.id());
			deop(helper, player);
			check(helper, HeritageServer.operatorChoice(player) == null && HeritageServer.activeHeritage(player) == null,
					"losing operator kept the pick");
			helper.succeed();
		} finally {
			remove(helper, player);
		}
	}

	@GameTest
	public void nonOperatorCannotPick(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		try {
			HeritageServer.joinForTest(player);
			HeritageServer.chooseForTest(player, Heritages.ARTIFICE.id());
			check(helper, HeritageServer.activeHeritage(player) == null, "a non-operator picked a heritage");
			helper.succeed();
		} finally {
			remove(helper, player);
		}
	}

	@GameTest
	public void artificeFollowsTheConfig(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		Set<UUID> saved = HearthConfig.artificeOwners();
		try {
			HearthConfig.setArtificeOwnersForTest(Set.of(player.getUUID()));
			HeritageServer.joinForTest(player);
			check(helper, is(HeritageServer.heritage(player), Heritages.ARTIFICE.id()), "configured owner did not get Artifice");
			op(helper, player, LevelBasedPermissionSet.GAMEMASTER);
			check(helper, is(HeritageServer.heritage(player), Heritages.OPERATOR.id()), "owner who is op did not get Operator");
			deop(helper, player);
			check(helper, is(HeritageServer.heritage(player), Heritages.ARTIFICE.id()), "owner did not get Artifice back after deop");
			HearthConfig.setArtificeOwnersForTest(Set.of());
			HeritageServer.refresh(player, false);
			check(helper, HeritageServer.heritage(player) == null, "Artifice stayed after removal from the config");
			helper.succeed();
		} finally {
			HearthConfig.setArtificeOwnersForTest(saved);
			remove(helper, player);
		}
	}
}

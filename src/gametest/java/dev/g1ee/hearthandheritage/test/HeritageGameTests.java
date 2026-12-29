package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.util.Optional;

import static dev.g1ee.hearthandheritage.test.TestHelpers.check;
import static dev.g1ee.hearthandheritage.test.TestHelpers.player;
import static dev.g1ee.hearthandheritage.test.TestHelpers.remove;

/** Heritage assignment: the basic pool, operators, and worlds that still have a removed heritage saved. */
public final class HeritageGameTests {
	private static void op(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().getServer().getPlayerList().op(player.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
	}

	@GameTest
	public void firstJoinRollsFromTheBasicPool(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		try {
			HeritageServer.setHeritageForTest(player, null);
			HeritageServer.joinForTest(player);
			check(helper, Heritages.basicPool().contains(HeritageServer.activeHeritage(player)), "got " + HeritageServer.heritage(player));
			check(helper, !Heritages.basicPool().contains(Kindling.HERITAGE), "Kindling can be rolled");
			helper.succeed();
		} finally {
			remove(helper, player);
		}
	}

	@GameTest
	public void operatorsGetNoSpecialHeritage(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		try {
			op(helper, player);
			HeritageServer.setHeritageForTest(player, null);
			HeritageServer.joinForTest(player);
			check(helper, Heritages.basicPool().contains(HeritageServer.activeHeritage(player)), "being op gave " + HeritageServer.heritage(player));
			helper.succeed();
		} finally {
			remove(helper, player);
		}
	}

	/** Older worlds can have Operator (with the operator's pick) or Artifice saved on players. */
	@GameTest
	public void savedOperatorIsReplacedOnJoin(GameTestHelper helper) {
		removedHeritageIsReplacedOnJoin(helper, "operator");
	}

	@GameTest
	public void savedArtificeIsReplacedOnJoin(GameTestHelper helper) {
		removedHeritageIsReplacedOnJoin(helper, "artifice");
	}

	private static void removedHeritageIsReplacedOnJoin(GameTestHelper helper, String heritage) {
		ServerPlayer other = loadedWith(helper, heritage);
		ServerPlayer owner = loadedWith(helper, heritage);
		try {
			op(helper, other);
			HeritageServer.joinForTest(other);
			check(helper, Heritages.basicPool().contains(HeritageServer.activeHeritage(other)), "kept " + HeritageServer.heritage(other));
			op(helper, owner);
			Kindling.addOwnerForTest(owner.getUUID());
			HeritageServer.joinForTest(owner);
			check(helper, HeritageServer.activeHeritage(owner) == Kindling.HERITAGE, "Kindling's owner got " + HeritageServer.heritage(owner));
			helper.succeed();
		} finally {
			remove(helper, other);
			remove(helper, owner);
		}
	}

	/** A player loaded from save data written while that heritage existed. */
	private static ServerPlayer loadedWith(GameTestHelper helper, String heritage) {
		ServerPlayer player = player(helper);
		HeritageServer.setHeritageForTest(player, HearthAndHeritage.id(heritage));
		TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, player.registryAccess());
		player.saveWithoutId(output);
		CompoundTag saved = output.buildResult();
		CompoundTag attachments = saved.getCompoundOrEmpty("fabric:attachments");
		check(helper, attachments.contains("hearth_and_heritage:heritage"), "the heritage was not saved: " + saved);
		attachments.putString("hearth_and_heritage:operator_choice", "hearth_and_heritage:artifice");
		HeritageServer.setHeritageForTest(player, null);
		player.load(TagValueInput.create(ProblemReporter.DISCARDING, player.registryAccess(), saved));
		check(helper, HearthAndHeritage.id(heritage).equals(HeritageServer.heritage(player)), "the old heritage was not loaded");
		return player;
	}
}

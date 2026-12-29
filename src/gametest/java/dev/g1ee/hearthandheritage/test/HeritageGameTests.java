package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ember.Ember;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.worldheart.WorldHeart;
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

	/** Runs the command with the server's permissions on the player, who is named by a selector. */
	private static void switchWithCommand(GameTestHelper helper, ServerPlayer player, String heritage) {
		var server = helper.getLevel().getServer();
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withEntity(player),
				"hearth_and_heritage heritage " + heritage + " @s");
	}

	@GameTest
	public void commandSwitchesKindlingsOwnerAndBack(GameTestHelper helper) {
		ServerPlayer owner = player(helper);
		try {
			Kindling.addOwnerForTest(owner.getUUID());
			HeritageServer.joinForTest(owner);
			Kindling.equipped(owner).setItem(0, WorldHeart.ITEM.getDefaultInstance());

			switchWithCommand(helper, owner, "ember");
			check(helper, HeritageServer.activeHeritage(owner) == Ember.HERITAGE, "got " + HeritageServer.heritage(owner));
			reload(owner);
			HeritageServer.joinForTest(owner);
			check(helper, HeritageServer.activeHeritage(owner) == Ember.HERITAGE, "rejoining gave " + HeritageServer.heritage(owner));

			helper.runAfterDelay(2, () -> {
				try {
					check(helper, owner.getInventory().contains(stack -> stack.is(WorldHeart.ITEM)), "the artifact did not go back to the inventory");
					switchWithCommand(helper, owner, "kindling");
					HeritageServer.joinForTest(owner);
					check(helper, HeritageServer.activeHeritage(owner) == Kindling.HERITAGE, "back to " + HeritageServer.heritage(owner));
					helper.succeed();
				} finally {
					remove(helper, owner);
				}
			});
		} catch (RuntimeException e) {
			remove(helper, owner);
			throw e;
		}
	}

	@GameTest
	public void commandNeverGivesKindlingToSomeoneElse(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		try {
			HeritageServer.setHeritageForTest(player, null);
			switchWithCommand(helper, player, "ember");
			check(helper, HeritageServer.activeHeritage(player) == Ember.HERITAGE, "the command does not reach the player");
			switchWithCommand(helper, player, "kindling");
			check(helper, HeritageServer.activeHeritage(player) == Ember.HERITAGE, "someone else got " + HeritageServer.heritage(player));
			helper.succeed();
		} finally {
			remove(helper, player);
		}
	}

	@GameTest
	public void commandNeedsAnAdmin(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		try {
			HeritageServer.setHeritageForTest(player, null);
			var commands = helper.getLevel().getServer().getCommands();
			commands.performPrefixedCommand(player.createCommandSourceStack(), "hearth_and_heritage heritage ember");
			check(helper, HeritageServer.heritage(player) == null, "a normal player could use it");
			helper.getLevel().getServer().getPlayerList().op(player.nameAndId(), Optional.of(LevelBasedPermissionSet.ADMIN), Optional.empty());
			commands.performPrefixedCommand(player.createCommandSourceStack(), "hearth_and_heritage heritage ember");
			check(helper, HeritageServer.activeHeritage(player) == Ember.HERITAGE, "an admin could not switch themselves");
			helper.succeed();
		} finally {
			remove(helper, player);
		}
	}

	/** Saves the player and loads them again. */
	private static void reload(ServerPlayer player) {
		TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, player.registryAccess());
		player.saveWithoutId(output);
		CompoundTag saved = output.buildResult();
		HeritageServer.setHeritageForTest(player, null);
		player.load(TagValueInput.create(ProblemReporter.DISCARDING, player.registryAccess(), saved));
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

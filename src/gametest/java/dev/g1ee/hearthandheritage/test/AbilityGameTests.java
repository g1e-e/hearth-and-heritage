package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.ability.Abilities;
import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.ability.StackingAbility;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

import static dev.g1ee.hearthandheritage.test.TestHelpers.check;
import static dev.g1ee.hearthandheritage.test.TestHelpers.player;
import static dev.g1ee.hearthandheritage.test.TestHelpers.remove;

/** The ability button: instant abilities and their cooldown, stacking buffs and their decay. */
public final class AbilityGameTests {
	@GameTest(maxTicks = 100)
	public void instantFiresThenCoolsDown(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		HeritageServer.setHeritageForTest(player, TestContent.instantHeritage.id());
		AbilityServer.pressButtonForTest(player);
		AbilityServer.pressButtonForTest(player);
		check(helper, TestContent.log(player).equals(List.of("instant")), "expected one firing during the cooldown, got " + TestContent.log(player));
		helper.runAfterDelay(TestContent.INSTANT_COOLDOWN + 1, () -> {
			AbilityServer.pressButtonForTest(player);
			check(helper, TestContent.log(player).size() == 2, "did not fire again after the cooldown: " + TestContent.log(player));
			remove(helper, player);
			helper.succeed();
		});
	}

	@GameTest
	public void noHeritageMeansNoAbility(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		HeritageServer.setHeritageForTest(player, null);
		AbilityServer.pressButtonForTest(player);
		check(helper, AbilityServer.currentAbility(player) == null && TestContent.log(player).isEmpty(), "something fired without a heritage");
		remove(helper, player);
		helper.succeed();
	}

	@GameTest(maxTicks = 100)
	public void stacksCapAndDecayOneAtATime(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		HeritageServer.setHeritageForTest(player, TestContent.stackingHeritage.id());
		StackingAbility stacking = (StackingAbility) Abilities.get(TestContent.id("stacking"));
		for (int i = 0; i < 5; i++) {
			AbilityServer.pressButtonForTest(player);
		}
		check(helper, AbilityServer.stacks(player, stacking) == 3, "stacks went past the max: " + AbilityServer.stacks(player, stacking));
		check(helper, TestContent.stacksSeen(player) == 3, "onStacksChanged did not see 3");
		helper.runAfterDelay(TestContent.STACK_DURATION + 1, () -> {
			check(helper, AbilityServer.stacks(player, stacking) == 2, "did not lose exactly one stack: " + AbilityServer.stacks(player, stacking));
			helper.runAfterDelay(TestContent.STACK_DURATION * 2 + 2, () -> {
				check(helper, AbilityServer.stacks(player, stacking) == 0 && TestContent.stacksSeen(player) == 0, "stacks did not run out");
				remove(helper, player);
				helper.succeed();
			});
		});
	}

	@GameTest
	public void changingHeritageClearsStacks(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		HeritageServer.setHeritageForTest(player, TestContent.stackingHeritage.id());
		StackingAbility stacking = (StackingAbility) Abilities.get(TestContent.id("stacking"));
		AbilityServer.pressButtonForTest(player);
		AbilityServer.pressButtonForTest(player);
		HeritageServer.setHeritageForTest(player, TestContent.instantHeritage.id());
		check(helper, AbilityServer.stacks(player, stacking) == 0 && TestContent.stacksSeen(player) == 0, "stacks survived a heritage change");
		remove(helper, player);
		helper.succeed();
	}
}

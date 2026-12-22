package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.ability.input.ClientKey;
import dev.g1ee.hearthandheritage.ability.input.InputButton;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

import static dev.g1ee.hearthandheritage.test.TestHelpers.check;
import static dev.g1ee.hearthandheritage.test.TestHelpers.player;
import static dev.g1ee.hearthandheritage.test.TestHelpers.remove;

/**
 * Awakenings: toggling with the button, the cooldown after it ends, slot selection, and the input
 * system (most specific binding wins, client-only keys, charge and hold triggers).
 * Slots of the test awakening: 0 strike (taps), 1 beam (charge on use), 2 flurry (hold on use).
 */
public final class AwakeningGameTests {
	private static ServerPlayer awakened(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		HeritageServer.setHeritageForTest(player, TestContent.awakeningHeritage.id());
		AbilityServer.pressButtonForTest(player);
		check(helper, AbilityServer.awakening(player) == TestContent.awakening, "the button did not awaken");
		return player;
	}

	private static void tap(ServerPlayer player, int slot, InputButton button, int keys) {
		AbilityServer.inputForTest(player, slot, button, true, keys);
		AbilityServer.inputForTest(player, slot, button, false, keys);
	}

	@GameTest(maxTicks = 100)
	public void buttonTogglesAndCooldownStartsOnExit(GameTestHelper helper) {
		ServerPlayer player = awakened(helper);
		AbilityServer.pressButtonForTest(player);
		check(helper, AbilityServer.awakening(player) == null, "the button did not end the awakening");
		AbilityServer.pressButtonForTest(player);
		check(helper, AbilityServer.awakening(player) == null, "re-awakened during the cooldown");
		check(helper, TestContent.log(player).equals(List.of("enter", "exit")), "wrong hooks: " + TestContent.log(player));
		helper.runAfterDelay(TestContent.AWAKENING_COOLDOWN + 1, () -> {
			AbilityServer.pressButtonForTest(player);
			check(helper, AbilityServer.awakening(player) != null, "could not awaken after the cooldown");
			remove(helper, player);
			helper.succeed();
		});
	}

	@GameTest
	public void mostSpecificBindingWins(GameTestHelper helper) {
		ServerPlayer player = awakened(helper);
		int jump = ClientKey.JUMP.bit();
		tap(player, 0, InputButton.ATTACK, 0);
		tap(player, 0, InputButton.ATTACK, jump);
		player.setShiftKeyDown(true);
		tap(player, 0, InputButton.ATTACK, 0);
		tap(player, 0, InputButton.ATTACK, jump);
		player.setShiftKeyDown(false);
		tap(player, 0, InputButton.USE, 0); // strike has no use binding: nothing
		List<String> expected = List.of("enter", "strike", "jump_strike", "sneak_strike", "sneak_jump_strike");
		check(helper, TestContent.log(player).equals(expected), "expected " + expected + ", got " + TestContent.log(player));
		remove(helper, player);
		helper.succeed();
	}

	@GameTest
	public void onlyTheSelectedSlotFires(GameTestHelper helper) {
		ServerPlayer player = awakened(helper);
		tap(player, 1, InputButton.ATTACK, 0); // slot 1 is not selected
		AbilityServer.selectForTest(player, 7); // out of range
		check(helper, AbilityServer.selectedSlot(player) == 0, "selected a slot that does not exist");
		AbilityServer.selectForTest(player, 1);
		tap(player, 0, InputButton.ATTACK, 0); // slot 0 no longer selected
		check(helper, TestContent.log(player).equals(List.of("enter")), "a skill fired from an unselected slot: " + TestContent.log(player));
		remove(helper, player);
		helper.succeed();
	}

	@GameTest(maxTicks = 100)
	public void chargeFiresOnReleaseOnlyAfterTheMinimum(GameTestHelper helper) {
		ServerPlayer player = awakened(helper);
		AbilityServer.selectForTest(player, 1);
		tap(player, 1, InputButton.USE, 0); // released at once: below the minimum
		AbilityServer.inputForTest(player, 1, InputButton.USE, true, 0);
		helper.runAfterDelay(TestContent.CHARGE_MAX + 10, () -> {
			AbilityServer.inputForTest(player, 1, InputButton.USE, false, 0);
			check(helper, TestContent.log(player).equals(List.of("enter", "beam:" + TestContent.CHARGE_MAX)),
					"expected one capped charge, got " + TestContent.log(player));
			remove(helper, player);
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 100)
	public void holdRepeatsUntilReleased(GameTestHelper helper) {
		ServerPlayer player = awakened(helper);
		AbilityServer.selectForTest(player, 2);
		AbilityServer.inputForTest(player, 2, InputButton.USE, true, 0);
		helper.runAfterDelay(TestContent.HOLD_INTERVAL * 3 + 2, () -> {
			AbilityServer.inputForTest(player, 2, InputButton.USE, false, 0);
			long fired = TestContent.log(player).stream().filter("flurry"::equals).count();
			check(helper, fired >= 3 && fired <= 5, "expected about 4 firings while held, got " + fired);
			helper.runAfterDelay(TestContent.HOLD_INTERVAL * 2, () -> {
				long after = TestContent.log(player).stream().filter("flurry"::equals).count();
				check(helper, after == fired, "kept firing after release");
				remove(helper, player);
				helper.succeed();
			});
		});
	}

	@GameTest
	public void heritageChangeEndsTheAwakening(GameTestHelper helper) {
		ServerPlayer player = awakened(helper);
		HeritageServer.setHeritageForTest(player, TestContent.instantHeritage.id());
		check(helper, AbilityServer.awakening(player) == null, "the awakening survived a heritage change");
		check(helper, TestContent.log(player).equals(List.of("enter", "exit")), "exit hook did not run: " + TestContent.log(player));
		remove(helper, player);
		helper.succeed();
	}
}

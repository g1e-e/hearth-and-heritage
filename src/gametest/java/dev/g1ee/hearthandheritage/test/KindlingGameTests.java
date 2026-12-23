package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.ability.input.InputButton;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import dev.g1ee.hearthandheritage.kindling.Artifact;
import dev.g1ee.hearthandheritage.kindling.ArtifactSlot;
import dev.g1ee.hearthandheritage.kindling.EquippedArtifacts;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.kindling.KindlingServer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.util.List;
import java.util.Optional;

import static dev.g1ee.hearthandheritage.test.TestHelpers.check;
import static dev.g1ee.hearthandheritage.test.TestHelpers.player;
import static dev.g1ee.hearthandheritage.test.TestHelpers.remove;

/**
 * Kindling: who can hold it, the artifact slots, awakening with them, passives, attunement, The
 * Hearth, reverting and death.
 */
public final class KindlingGameTests {
	private static ServerPlayer kindling(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		Kindling.addOwnerForTest(player.getUUID());
		HeritageServer.joinForTest(player);
		check(helper, HeritageServer.activeHeritage(player) == Kindling.HERITAGE, "the owner did not get Kindling");
		ArtifactSlot.addTo(player.inventoryMenu, player); // the mock client does not announce the mod
		return player;
	}

	private static ServerPlayer hearth(GameTestHelper helper, Artifact attuned) {
		ServerPlayer player = kindling(helper);
		equip(player, 0, attuned.item());
		KindlingServer.addProgressForTest(player, attuned, KindlingServer.requiredTicks(attuned));
		check(helper, Kindling.isHearth(player), "full attunement did not evolve the player");
		return player;
	}

	private static int slot(ServerPlayer player, int artifactSlot) {
		return ArtifactSlot.firstIndex(player.inventoryMenu) + artifactSlot;
	}

	/** Places an item with the mouse, as a player would. */
	private static void equip(ServerPlayer player, int artifactSlot, Item item) {
		player.inventoryMenu.setCarried(new ItemStack(item));
		player.inventoryMenu.clicked(slot(player, artifactSlot), 0, ContainerInput.PICKUP, player);
		player.getInventory().placeItemBackInInventory(player.inventoryMenu.getCarried());
		player.inventoryMenu.setCarried(ItemStack.EMPTY);
	}

	private static boolean holds(ServerPlayer player, int artifactSlot, Item item) {
		return Kindling.equipped(player).getItem(artifactSlot).is(item);
	}

	private static void tap(ServerPlayer player, int slot, InputButton button) {
		AbilityServer.inputForTest(player, slot, button, true, 0);
		AbilityServer.inputForTest(player, slot, button, false, 0);
	}

	private static List<String> log(ServerPlayer player) {
		return TestContent.log(player);
	}

	private static void expect(GameTestHelper helper, ServerPlayer player, String... entries) {
		check(helper, log(player).equals(List.of(entries)), "expected " + List.of(entries) + ", got " + log(player));
	}

	@GameTest
	public void onlyTheOwnerCanHoldIt(GameTestHelper helper) {
		ServerPlayer other = player(helper);
		HeritageServer.joinForTest(other);
		helper.getLevel().getServer().getPlayerList().op(other.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
		HeritageServer.chooseForTest(other, Kindling.ID);
		check(helper, HeritageServer.activeHeritage(other) == null, "another operator picked Kindling");
		check(helper, !Heritages.choosableBy(other.getUUID()).contains(Kindling.HERITAGE), "Kindling is offered to other operators");
		HeritageServer.setHeritageForTest(other, null);
		remove(helper, other);

		ServerPlayer owner = kindling(helper);
		helper.getLevel().getServer().getPlayerList().op(owner.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
		HeritageServer.chooseForTest(owner, Kindling.ID);
		check(helper, HeritageServer.activeHeritage(owner) == Kindling.HERITAGE, "the owner could not pick Kindling as an operator");
		remove(helper, owner);
		helper.succeed();
	}

	@GameTest
	public void kindlingHasOneSlotForArtifactsOnly(GameTestHelper helper) {
		ServerPlayer player = kindling(helper);
		equip(player, 0, Items.STICK);
		check(helper, Kindling.equipped(player).isEmpty(), "a stick was equipped");
		equip(player, 1, Items.ECHO_SHARD);
		check(helper, Kindling.equipped(player).isEmpty(), "a Kindling used a second slot");
		equip(player, 0, Items.ECHO_SHARD);
		check(helper, holds(player, 0, Items.ECHO_SHARD), "the artifact was not equipped");
		check(helper, player.getMainHandItem().getItem() != Items.ECHO_SHARD || player.getInventory().countItem(Items.ECHO_SHARD) == 1,
				"the equipped artifact is also in the hand");
		// Swapping with the cursor.
		player.inventoryMenu.setCarried(new ItemStack(Items.NETHER_STAR));
		player.inventoryMenu.clicked(slot(player, 0), 0, ContainerInput.PICKUP, player);
		check(helper, holds(player, 0, Items.NETHER_STAR) && player.inventoryMenu.getCarried().is(Items.ECHO_SHARD), "did not swap artifacts");
		remove(helper, player);
		helper.succeed();
	}

	@GameTest
	public void shiftClickEquipsOneAndTakesItBack(GameTestHelper helper) {
		ServerPlayer player = kindling(helper);
		player.getInventory().clearContent();
		player.getInventory().setItem(0, new ItemStack(Items.ECHO_SHARD, 5));
		player.inventoryMenu.clicked(InventoryMenu.USE_ROW_SLOT_START, 0, ContainerInput.QUICK_MOVE, player);
		check(helper, holds(player, 0, Items.ECHO_SHARD) && Kindling.equipped(player).getItem(0).getCount() == 1, "shift-click did not equip exactly one");
		check(helper, player.getInventory().getItem(0).getCount() == 4, "the rest of the stack moved: " + player.getInventory().getItem(0));
		player.inventoryMenu.clicked(slot(player, 0), 0, ContainerInput.QUICK_MOVE, player);
		check(helper, Kindling.equipped(player).isEmpty() && player.getInventory().countItem(Items.ECHO_SHARD) == 5, "shift-click did not take it back");
		remove(helper, player);
		helper.succeed();
	}

	@GameTest(maxTicks = 60)
	public void awakeningUsesTheEquippedArtifact(GameTestHelper helper) {
		ServerPlayer player = kindling(helper);
		player.getInventory().clearContent();
		AbilityServer.pressButtonForTest(player);
		check(helper, AbilityServer.awakening(player) == null, "awakened with nothing equipped");
		equip(player, 0, Items.ECHO_SHARD);
		AbilityServer.pressButtonForTest(player);
		check(helper, AbilityServer.awakening(player) == Kindling.AWAKENING, "did not awaken");
		check(helper, player.getMainHandItem().isEmpty(), "awakening put something in the hand: " + player.getMainHandItem());
		tap(player, 0, InputButton.USE);
		tap(player, 0, InputButton.USE); // on its own cooldown
		tap(player, 0, InputButton.ATTACK); // which attack does not share
		expect(helper, player, "shard:use", "shard");
		helper.runAfterDelay(2, () -> {
			expect(helper, player, "shard:use", "shard", "shard:start");
			player.inventoryMenu.clicked(slot(player, 0), 0, ContainerInput.PICKUP, player);
			tap(player, 0, InputButton.ATTACK); // gone at once
			helper.runAfterDelay(2, () -> {
				expect(helper, player, "shard:use", "shard", "shard:start", "shard:stop");
				check(helper, AbilityServer.awakening(player) == null, "stayed awakened without an artifact");
				remove(helper, player);
				helper.succeed();
			});
		});
	}

	@GameTest(maxTicks = 500)
	public void onlyRealUseAttunes(GameTestHelper helper) {
		ServerPlayer player = kindling(helper);
		equip(player, 0, Items.ECHO_SHARD);
		AbilityServer.pressButtonForTest(player);
		helper.runAfterDelay(60, () -> {
			check(helper, KindlingServer.attunement(player).progress().isEmpty(), "standing around awakened gave attunement");
			tap(player, 0, InputButton.ATTACK);
			helper.runAfterDelay(300, () -> {
				int progress = KindlingServer.attunement(player).progressOf(TestContent.shard.id());
				check(helper, progress == 200, "one use should count for 200 ticks, got " + progress);
				remove(helper, player);
				helper.succeed();
			});
		});
	}

	@GameTest(maxTicks = 60)
	public void theHearthHasThreeSlotsAndTheAttunedPower(GameTestHelper helper) {
		ServerPlayer player = hearth(helper, TestContent.shard);
		check(helper, Kindling.equipped(player).isEmpty() && player.getInventory().countItem(Items.ECHO_SHARD) == 1, "evolving did not give the item back");
		check(helper, Kindling.unlockedSlots(player) == EquippedArtifacts.SIZE && Kindling.hotbar(player).size() == 4, "wrong number of slots");
		equip(player, 0, Items.ECHO_SHARD);
		check(helper, Kindling.equipped(player).isEmpty(), "equipped the attuned artifact");
		equip(player, 2, Items.HEART_OF_THE_SEA);
		equip(player, 1, Items.HEART_OF_THE_SEA);
		check(helper, holds(player, 2, Items.HEART_OF_THE_SEA) && !holds(player, 1, Items.HEART_OF_THE_SEA), "equipped the same artifact twice");
		helper.runAfterDelay(2, () -> {
			expect(helper, player, "shard:start"); // the attuned passive, without awakening
			AbilityServer.pressButtonForTest(player);
			check(helper, AbilityServer.selectedSlot(player) == 1, "awakening should start on the first equipped slot");
			AbilityServer.selectForTest(player, Kindling.ATTUNED_SLOT);
			tap(player, 0, InputButton.ATTACK);
			helper.runAfterDelay(2, () -> {
				expect(helper, player, "shard:start", "shard");
				AbilityServer.selectForTest(player, 3);
				tap(player, 3, InputButton.ATTACK);
				helper.runAfterDelay(2, () -> {
					expect(helper, player, "shard:start", "shard", "heart", "heart:start");
					AbilityServer.selectForTest(player, 1); // an empty slot
					tap(player, 1, InputButton.ATTACK);
					helper.runAfterDelay(2, () -> {
						expect(helper, player, "shard:start", "shard", "heart", "heart:start", "heart:stop");
						remove(helper, player);
						helper.succeed();
					});
				});
			});
		});
	}

	@GameTest(maxTicks = 60)
	public void revertingLosesOnlyThatAttunement(GameTestHelper helper) {
		ServerPlayer player = kindling(helper);
		KindlingServer.addProgressForTest(player, TestContent.heart, 100);
		equip(player, 0, Items.ECHO_SHARD);
		KindlingServer.addProgressForTest(player, TestContent.shard, KindlingServer.requiredTicks(TestContent.shard));
		equip(player, 0, Items.HEART_OF_THE_SEA);
		equip(player, 2, Items.NETHER_STAR);
		AbilityServer.pressButtonForTest(player);
		KindlingServer.revertForTest(player);
		check(helper, !Kindling.isHearth(player) && Kindling.unlockedSlots(player) == 1, "still The Hearth");
		check(helper, AbilityServer.awakening(player) == null, "still awakened");
		check(helper, KindlingServer.attunement(player).progressOf(TestContent.shard.id()) == 0, "kept the lost attunement's progress");
		check(helper, KindlingServer.attunement(player).progressOf(TestContent.heart.id()) == 100, "lost another artifact's progress");
		check(helper, holds(player, 0, Items.HEART_OF_THE_SEA), "lost the artifact in the slot that is left");
		check(helper, player.getInventory().countItem(Items.NETHER_STAR) == 1 && Kindling.equipped(player).getItem(2).isEmpty(),
				"did not give back the artifact from a locked slot");
		remove(helper, player);
		helper.succeed();
	}

	/** Saves and loads the player the way a relog does. */
	@GameTest
	public void slotsAndAttunementAreSaved(GameTestHelper helper) {
		ServerPlayer player = hearth(helper, TestContent.shard);
		KindlingServer.addProgressForTest(player, TestContent.star, 40);
		equip(player, 1, Items.HEART_OF_THE_SEA);
		TagValueOutput saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, player.registryAccess());
		player.saveWithoutId(saved);
		ServerPlayer loaded = player(helper);
		loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, player.registryAccess(), saved.buildResult()));
		check(helper, KindlingServer.attunement(loaded).equals(KindlingServer.attunement(player)), "attunement was not saved: " + KindlingServer.attunement(loaded));
		check(helper, holds(loaded, 1, Items.HEART_OF_THE_SEA) && Kindling.equipped(loaded).getItem(0).isEmpty(), "slots were not saved: " + Kindling.equipped(loaded).getItems());
		remove(helper, player);
		loaded.discard();
		helper.succeed();
	}

	@GameTest(maxTicks = 60)
	public void losingTheHeritageGivesArtifactsBack(GameTestHelper helper) {
		ServerPlayer player = kindling(helper);
		equip(player, 0, Items.NETHER_STAR);
		helper.getLevel().getServer().getPlayerList().op(player.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
		helper.runAfterDelay(2, () -> {
			check(helper, Kindling.equipped(player).isEmpty() && player.getInventory().countItem(Items.NETHER_STAR) == 1, "the artifact is stuck");
			remove(helper, player);
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 60)
	public void deathDropsArtifactsAndKeepsAttunement(GameTestHelper helper) {
		ServerPlayer player = hearth(helper, TestContent.shard);
		player.getInventory().clearContent();
		equip(player, 0, Items.HEART_OF_THE_SEA);
		equip(player, 2, Items.NETHER_STAR);
		helper.runAfterDelay(2, () -> {
			var box = player.getBoundingBox().inflate(4.0);
			// Not kill(): the mock client never finishes loading, which makes the player invulnerable.
			player.setHealth(0.0F);
			player.die(helper.getLevel().damageSources().genericKill());
			check(helper, Kindling.equipped(player).isEmpty(), "artifacts stayed equipped after death");
			List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, box);
			check(helper, drops.stream().filter(e -> e.getItem().is(Items.NETHER_STAR) || e.getItem().is(Items.HEART_OF_THE_SEA)).count() == 2,
					"expected both artifacts on the ground, got " + drops);
			drops.forEach(ItemEntity::discard);
			check(helper, log(player).getLast().equals("shard:stop"), "the attuned passive did not stop on death: " + log(player));
			ServerPlayer respawned = helper.getLevel().getServer().getPlayerList().respawn(player, false, net.minecraft.world.entity.Entity.RemovalReason.KILLED);
			check(helper, Kindling.isHearth(respawned) && Kindling.isActive(respawned), "death lost the attunement");
			remove(helper, respawned);
			helper.succeed();
		});
	}
}

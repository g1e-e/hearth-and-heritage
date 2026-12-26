package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.ability.input.InputButton;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import dev.g1ee.hearthandheritage.worldheart.WorldHeart;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.phys.Vec3;

import static dev.g1ee.hearthandheritage.test.KindlingGameTests.equip;
import static dev.g1ee.hearthandheritage.test.KindlingGameTests.hearth;
import static dev.g1ee.hearthandheritage.test.KindlingGameTests.kindling;
import static dev.g1ee.hearthandheritage.test.TestHelpers.check;
import static dev.g1ee.hearthandheritage.test.TestHelpers.player;
import static dev.g1ee.hearthandheritage.test.TestHelpers.remove;

/** The World Heart and the ritual that makes it. */
public final class WorldHeartGameTests {
	private static final BlockPos BEACON = new BlockPos(1, 2, 1);
	private static final BlockPos EGG = BEACON.above();
	/** Longer than a beacon takes to notice its base. */
	private static final int BEACON_TICKS = 100;

	private static void build(GameTestHelper helper, boolean base) {
		if (base) {
			for (int x = 0; x < 3; x++) {
				for (int z = 0; z < 3; z++) {
					helper.setBlock(new BlockPos(x, 1, z), Blocks.IRON_BLOCK);
				}
			}
		}
		helper.setBlock(BEACON, Blocks.BEACON);
		helper.setBlock(EGG, Blocks.DRAGON_EGG);
	}

	private static void strike(GameTestHelper helper, BlockPos pos) {
		LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(helper.getLevel(), EntitySpawnReason.TRIGGERED);
		bolt.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(pos)));
		helper.getLevel().addFreshEntity(bolt);
	}

	private static boolean active(GameTestHelper helper) {
		return !helper.getBlockEntity(BEACON, BeaconBlockEntity.class).getBeamSections().isEmpty();
	}

	/** Strikes the egg's own block, so this also checks that the item survives the bolt that made it. */
	@GameTest(maxTicks = 250)
	public void lightningTurnsTheEggIntoTheWorldHeart(GameTestHelper helper) {
		build(helper, true);
		helper.runAfterDelay(BEACON_TICKS, () -> {
			check(helper, active(helper), "the beacon did not activate under the egg");
			strike(helper, EGG);
		});
		helper.runAfterDelay(BEACON_TICKS + 60, () -> {
			helper.assertBlockNotPresent(Blocks.DRAGON_EGG, EGG);
			helper.assertBlockPresent(Blocks.BEACON, BEACON);
			helper.assertItemEntityCountIs(WorldHeart.ITEM, EGG, 5.0, 1);
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 250)
	public void lightningCountsUpToFiveBlocksAway(GameTestHelper helper) {
		build(helper, true);
		helper.runAfterDelay(BEACON_TICKS, () -> strike(helper, EGG.east(6)));
		helper.runAfterDelay(BEACON_TICKS + 20, () -> {
			helper.assertBlockPresent(Blocks.DRAGON_EGG, EGG);
			strike(helper, EGG.east(5));
		});
		helper.runAfterDelay(BEACON_TICKS + 40, () -> {
			helper.assertItemEntityCountIs(WorldHeart.ITEM, EGG, 5.0, 1);
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 250)
	public void anInactiveBeaconDoesNothing(GameTestHelper helper) {
		build(helper, false);
		helper.runAfterDelay(BEACON_TICKS, () -> {
			check(helper, !active(helper), "a beacon without a base is active");
			strike(helper, EGG);
		});
		helper.runAfterDelay(BEACON_TICKS + 20, () -> {
			helper.assertBlockPresent(Blocks.DRAGON_EGG, EGG);
			helper.succeed();
		});
	}

	@GameTest
	public void onlyKindlingCanEquipIt(GameTestHelper helper) {
		ItemStack heart = new ItemStack(WorldHeart.ITEM);
		ServerPlayer player = player(helper);
		check(helper, !Kindling.canEquip(player, 0, heart), "equippable without the heritage");
		Kindling.addOwnerForTest(player.getUUID());
		HeritageServer.joinForTest(player);
		check(helper, Kindling.canEquip(player, 0, heart), "Kindling could not equip it");
		remove(helper, player);
		helper.succeed();
	}

	// --- the passive: never hungry ----------------------------------------------------------------

	private static void starve(ServerPlayer player) {
		player.getFoodData().setFoodLevel(6);
		player.getFoodData().setSaturation(0.0F);
	}

	private static boolean isFull(ServerPlayer player) {
		FoodData food = player.getFoodData();
		return food.getFoodLevel() == 20 && food.getSaturationLevel() == 20.0F;
	}

	/** Tries to eat one of these from the main hand; the mock player's own ticks have to be run by hand. */
	private static boolean eats(ServerPlayer player, Item food) {
		ItemStack stack = new ItemStack(food, 2);
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
		player.gameMode.useItem(player, player.level(), stack, InteractionHand.MAIN_HAND);
		for (int i = 0; i < 40 && player.isUsingItem(); i++) {
			player.doTick();
		}
		return player.getMainHandItem().getCount() == 1;
	}

	@GameTest(maxTicks = 60)
	public void aKindlingIsFullOnlyWhileItIsAwakened(GameTestHelper helper) {
		ServerPlayer player = kindling(helper);
		equip(player, 0, WorldHeart.ITEM);
		starve(player);
		helper.runAfterDelay(2, () -> {
			check(helper, player.getFoodData().getFoodLevel() == 6, "filled up without awakening");
			AbilityServer.pressButtonForTest(player);
			helper.runAfterDelay(2, () -> {
				check(helper, isFull(player), "awakening did not fill hunger and saturation");
				check(helper, eats(player, Items.BREAD), "could not eat while full");
				AbilityServer.pressButtonForTest(player);
				player.getFoodData().setFoodLevel(20);
				check(helper, !eats(player, Items.BREAD), "can still eat while full after the awakening");
				starve(player);
				helper.runAfterDelay(2, () -> {
					check(helper, player.getFoodData().getFoodLevel() == 6, "still filled up after the awakening");
					remove(helper, player);
					helper.succeed();
				});
			});
		});
	}

	@GameTest(maxTicks = 60)
	public void theHearthIsAlwaysFull(GameTestHelper helper) {
		ServerPlayer player = hearth(helper, WorldHeart.ARTIFACT);
		starve(player);
		helper.runAfterDelay(2, () -> {
			check(helper, isFull(player), "attunement did not fill hunger and saturation");
			check(helper, eats(player, Items.BREAD), "could not eat while full");
			player.causeFoodExhaustion(40.0F);
			for (int i = 0; i < 10; i++) {
				player.doTick();
			}
			helper.runAfterDelay(2, () -> {
				check(helper, isFull(player), "exhaustion used up saturation");
				remove(helper, player);
				helper.succeed();
			});
		});
	}

	/** Use both grabs and eats, so what is in the hand decides. */
	@GameTest(maxTicks = 60)
	public void useWithFoodInHandDoesNotGrab(GameTestHelper helper) {
		ServerPlayer player = kindling(helper);
		equip(player, 0, WorldHeart.ITEM);
		AbilityServer.pressButtonForTest(player);
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD));
		AbilityServer.inputForTest(player, 0, InputButton.USE, true, 0);
		check(helper, TimeFreeze.boxes(helper.getLevel()).get(player.getUUID()) == null, "grabbed with food in hand");
		AbilityServer.inputForTest(player, 0, InputButton.USE, false, 0);
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
		AbilityServer.inputForTest(player, 0, InputButton.USE, true, 0);
		check(helper, TimeFreeze.boxes(helper.getLevel()).get(player.getUUID()) != null, "did not grab without food");
		AbilityServer.inputForTest(player, 0, InputButton.USE, false, 0);
		check(helper, TimeFreeze.boxes(helper.getLevel()).get(player.getUUID()) == null, "a short click did not cancel the grab");
		remove(helper, player);
		helper.succeed();
	}
}

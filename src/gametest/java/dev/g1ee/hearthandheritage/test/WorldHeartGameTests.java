package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.worldheart.GrabSettings;
import dev.g1ee.hearthandheritage.worldheart.WorldHeart;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.phys.Vec3;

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
	public void grabSpeedGrowsExponentially(GameTestHelper helper) {
		GrabSettings settings = new GrabSettings();
		check(helper, settings.problem() == null, "the default settings are refused: " + settings.problem());
		check(helper, settings.distance(0.0) == 0.0, "it moves out before it is held");
		check(helper, Math.abs(settings.distance(settings.launchSeconds) - settings.reach) < 1.0E-6, "it does not reach the end in time");
		// Exponential: every half second multiplies the ground covered by the same factor.
		double factor = Math.exp(settings.acceleration * 0.5);
		for (double t = 0.5; t < settings.launchSeconds; t += 0.5) {
			double before = settings.distance(t) - settings.distance(t - 0.5);
			double after = settings.distance(t + 0.5) - settings.distance(t);
			check(helper, Math.abs(after / before - factor) < 1.0E-6, "the speed grew by " + after / before + " at " + t + " s");
		}
		settings.launchSeconds = 0.0;
		check(helper, settings.problem() != null, "a launch in no time is accepted");
		helper.succeed();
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
}

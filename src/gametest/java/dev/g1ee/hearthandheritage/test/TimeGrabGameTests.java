package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.ability.input.InputButton;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.timefreeze.BoxSwap;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import dev.g1ee.hearthandheritage.timefreeze.FrozenBoxes;
import dev.g1ee.hearthandheritage.timefreeze.HeldTime;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import dev.g1ee.hearthandheritage.worldheart.WorldHeart;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static dev.g1ee.hearthandheritage.test.TestHelpers.check;
import static dev.g1ee.hearthandheritage.test.TestHelpers.player;
import static dev.g1ee.hearthandheritage.test.TestHelpers.remove;

/** The World Heart's grab: time stands still inside the cube, and two places trade everything they hold. */
public final class TimeGrabGameTests {
	/** A cube that holds exactly the blocks from {@code from} up to {@code from + size - 1} on each axis. */
	private static FreezeBox box(GameTestHelper helper, BlockPos from, int size) {
		Vec3 corner = Vec3.atLowerCornerOf(helper.absolutePos(from));
		return new FreezeBox(corner.add(size / 2.0, size / 2.0, size / 2.0), new Vec3(0, 0, 1), new Vec3(1, 0, 0), size / 2.0);
	}

	private static UUID freeze(GameTestHelper helper, FreezeBox box) {
		UUID owner = UUID.randomUUID();
		TimeFreeze.boxes(helper.getLevel()).put(owner, box);
		return owner;
	}

	private static void unfreeze(GameTestHelper helper, UUID owner) {
		TimeFreeze.boxes(helper.getLevel()).remove(owner);
		HeldTime.release(helper.getLevel());
	}

	private static void swap(GameTestHelper helper, FreezeBox box, Vec3i by) {
		ServerPlayer player = player(helper);
		BoxSwap swap = new BoxSwap(helper.getLevel(), player, box, by);
		swap.run();
		swap.settle();
		remove(helper, player);
	}

	@GameTest(maxTicks = 120)
	public void nothingInsideMovesOn(GameTestHelper helper) {
		BlockPos furnace = new BlockPos(1, 1, 1);
		helper.setBlock(furnace, Blocks.FURNACE);
		FurnaceBlockEntity entity = helper.getBlockEntity(furnace, FurnaceBlockEntity.class);
		entity.setItem(0, new ItemStack(Items.RAW_IRON, 8));
		entity.setItem(1, new ItemStack(Items.COAL));
		Pig pig = helper.spawn(EntityType.PIG, new BlockPos(2, 3, 2));
		// The lamp is inside, and what powers it comes from outside.
		BlockPos lamp = new BlockPos(3, 1, 3);
		helper.setBlock(lamp, Blocks.REDSTONE_LAMP);
		UUID owner = freeze(helper, box(helper, new BlockPos(0, 1, 0), 4));
		helper.setBlock(new BlockPos(3, 1, 4), Blocks.REDSTONE_BLOCK);
		BlockPos sand = new BlockPos(0, 3, 3);
		helper.setBlock(sand, Blocks.SAND);
		int age = pig.tickCount;
		Vec3 at = pig.position();
		helper.runAfterDelay(30, () -> {
			check(helper, pig.tickCount == age && pig.position().equals(at), "the pig fell or aged");
			check(helper, !helper.getBlockState(furnace).getValue(FurnaceBlock.LIT), "the furnace lit up");
			check(helper, !helper.getBlockState(lamp).getValue(RedstoneLampBlock.LIT), "the lamp lit up");
			helper.assertBlockPresent(Blocks.SAND, sand);
			unfreeze(helper, owner);
			check(helper, helper.getBlockState(lamp).getValue(RedstoneLampBlock.LIT), "the lamp did not notice the power afterwards");
		});
		helper.runAfterDelay(60, () -> {
			check(helper, pig.tickCount > age && pig.position().y < at.y, "the pig stayed frozen");
			check(helper, helper.getBlockState(furnace).getValue(FurnaceBlock.LIT), "the furnace stayed frozen");
			helper.assertBlockNotPresent(Blocks.SAND, sand); // it fell, like the pig
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 120)
	public void waterStopsAtTheEdge(GameTestHelper helper) {
		for (int x = 0; x < 6; x++) {
			for (int z = 0; z < 3; z++) {
				helper.setBlock(new BlockPos(x, 1, z), x < 5 && z == 1 && x > 0 ? Blocks.AIR : Blocks.GLASS);
				helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
			}
		}
		UUID owner = freeze(helper, box(helper, new BlockPos(3, 1, 0), 3));
		helper.setBlock(new BlockPos(1, 1, 1), Blocks.WATER);
		helper.runAfterDelay(40, () -> {
			helper.assertBlockPresent(Blocks.WATER, new BlockPos(2, 1, 1));
			helper.assertBlockPresent(Blocks.AIR, new BlockPos(3, 1, 1));
			unfreeze(helper, owner);
		});
		helper.runAfterDelay(80, () -> {
			helper.assertBlockPresent(Blocks.WATER, new BlockPos(4, 1, 1));
			helper.succeed();
		});
	}

	@GameTest
	public void everythingTradesPlaces(GameTestHelper helper) {
		BlockPos chest = new BlockPos(0, 1, 0);
		BlockPos cauldron = new BlockPos(1, 1, 0);
		BlockPos bedrock = new BlockPos(0, 2, 0);
		BlockPos portal = new BlockPos(2, 3, 2);
		Vec3i by = new Vec3i(4, 0, 0);
		helper.setBlock(chest, Blocks.CHEST);
		helper.getBlockEntity(chest, ChestBlockEntity.class).setItem(5, new ItemStack(Items.DIAMOND, 7));
		helper.setBlock(cauldron, Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 2));
		helper.setBlock(bedrock, Blocks.BEDROCK);
		helper.setBlock(bedrock.offset(by), Blocks.GOLD_BLOCK);
		helper.setBlock(portal, Blocks.END_PORTAL);
		helper.setBlock(portal.offset(by), Blocks.IRON_BLOCK);
		helper.setBlock(chest.offset(by), Blocks.BARREL);
		Pig here = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(1, 2, 1));
		Pig there = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(1, 2, 1).offset(by));
		Vec3 hereAt = here.position();
		Vec3 thereAt = there.position();
		swap(helper, box(helper, new BlockPos(0, 1, 0), 3), by);
		helper.assertBlockPresent(Blocks.BARREL, chest);
		helper.assertBlockPresent(Blocks.CHEST, chest.offset(by));
		check(helper, helper.getBlockEntity(chest.offset(by), ChestBlockEntity.class).getItem(5).getCount() == 7, "the chest lost its diamonds");
		check(helper, helper.getBlockState(cauldron.offset(by)).getValue(LayeredCauldronBlock.LEVEL) == 2, "the cauldron lost water");
		helper.assertBlockPresent(Blocks.GOLD_BLOCK, bedrock);
		helper.assertBlockPresent(Blocks.BEDROCK, bedrock.offset(by));
		helper.assertBlockPresent(Blocks.IRON_BLOCK, portal);
		helper.assertBlockPresent(Blocks.END_PORTAL, portal.offset(by));
		check(helper, here.position().equals(hereAt.add(4, 0, 0)) && there.position().equals(thereAt.add(-4, 0, 0)), "the pigs did not trade places");
		helper.assertEntityNotPresent(EntityType.ITEM);
		helper.succeed();
	}

	@GameTest
	public void netherPortalStaysLit(GameTestHelper helper) {
		Vec3i by = new Vec3i(0, 0, 3);
		for (int x = 0; x < 4; x++) {
			for (int y = 1; y < 6; y++) {
				boolean frame = x == 0 || x == 3 || y == 1 || y == 5;
				helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, y, 1)), (frame ? Blocks.OBSIDIAN : Blocks.NETHER_PORTAL).defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
			}
		}
		swap(helper, box(helper, new BlockPos(0, 1, 0), 5), by);
		helper.runAfterDelay(5, () -> {
			for (int x = 1; x < 3; x++) {
				for (int y = 2; y < 5; y++) {
					BlockPos pos = new BlockPos(x, y, 1);
					helper.assertBlockPresent(Blocks.AIR, pos);
					helper.assertBlockPresent(Blocks.NETHER_PORTAL, pos.offset(by));
					check(helper, helper.getLevel().getPoiManager().existsAtPosition(PoiTypes.NETHER_PORTAL, helper.absolutePos(pos.offset(by))), "nothing finds the portal there");
				}
			}
			helper.succeed();
		});
	}

	/** What a piston is just pushing arrives, too. */
	@GameTest
	public void movingPistonArrives(GameTestHelper helper) {
		BlockPos at = new BlockPos(1, 2, 1);
		Vec3i by = new Vec3i(4, 0, 0);
		BlockState moving = Blocks.MOVING_PISTON.defaultBlockState();
		BlockPos absolute = helper.absolutePos(at);
		helper.getLevel().setBlock(absolute, moving, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		helper.getLevel().setBlockEntity(MovingPistonBlock.newMovingBlockEntity(absolute, moving, Blocks.DIAMOND_BLOCK.defaultBlockState(), Direction.UP, true, false));
		helper.setBlock(at.offset(by), Blocks.GOLD_BLOCK);
		swap(helper, box(helper, new BlockPos(0, 1, 0), 3), by);
		helper.runAfterDelay(10, () -> {
			helper.assertBlockPresent(Blocks.GOLD_BLOCK, at);
			helper.assertBlockPresent(Blocks.DIAMOND_BLOCK, at.offset(by));
			helper.succeed();
		});
	}

	/** Where the two cubes overlap, no block may be lost or doubled. */
	@GameTest
	public void overlappingCubesKeepEveryBlock(GameTestHelper helper) {
		Block[] blocks = {Blocks.STONE, Blocks.DIRT, Blocks.OAK_PLANKS, Blocks.BRICKS, Blocks.GLASS, Blocks.COAL_ORE, Blocks.BOOKSHELF};
		Map<Block, Integer> before = new HashMap<>();
		int i = 0;
		for (BlockPos pos : BlockPos.betweenClosed(0, 1, 0, 6, 5, 4)) {
			Block block = blocks[(i++ * 5 + pos.getY()) % blocks.length];
			helper.setBlock(pos, block);
			before.merge(block, 1, Integer::sum);
		}
		Block corner = helper.getBlockState(new BlockPos(0, 1, 0)).getBlock();
		swap(helper, box(helper, new BlockPos(0, 1, 0), 4), new Vec3i(2, 1, 0));
		Map<Block, Integer> after = new HashMap<>();
		BlockPos.betweenClosed(0, 1, 0, 6, 5, 4).forEach(pos -> after.merge(helper.getBlockState(pos).getBlock(), 1, Integer::sum));
		check(helper, before.equals(after), "blocks changed from " + before + " to " + after);
		helper.assertBlockPresent(corner, new BlockPos(2, 2, 0));
		helper.succeed();
	}

	/** Blocks that would leave the world stay, and what was to go there fills the gaps. */
	@GameTest
	public void nothingIsLostAtTheEdgeOfTheWorld(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		BlockPos from = helper.absolutePos(BlockPos.ZERO).atY(helper.getLevel().getMinY());
		Block[] blocks = {Blocks.STONE, Blocks.DIRT, Blocks.OAK_PLANKS, Blocks.BRICKS, Blocks.GLASS};
		Map<Block, Integer> before = new HashMap<>();
		int i = 0;
		for (BlockPos pos : BlockPos.betweenClosed(from, from.offset(3, 5, 3))) {
			Block block = blocks[i++ * 3 % blocks.length];
			helper.getLevel().setBlockAndUpdate(pos, block.defaultBlockState());
			before.merge(block, 1, Integer::sum);
		}
		FreezeBox box = new FreezeBox(Vec3.atLowerCornerOf(from).add(2.0, 4.0, 2.0), new Vec3(0, 0, 1), new Vec3(1, 0, 0), 2.0);
		BoxSwap swap = new BoxSwap(helper.getLevel(), player, box, new Vec3i(0, -3, 0));
		swap.run();
		swap.settle();
		Map<Block, Integer> after = new HashMap<>();
		BlockPos.betweenClosed(from, from.offset(3, 5, 3)).forEach(pos -> after.merge(helper.getLevel().getBlockState(pos).getBlock(), 1, Integer::sum));
		check(helper, before.equals(after), "blocks changed from " + before + " to " + after);
		remove(helper, player);
		helper.succeed();
	}

	private static ServerPlayer wielder(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		player.setNoGravity(true);
		player.setYRot(0.0F);
		player.setXRot(0.0F);
		Kindling.addOwnerForTest(player.getUUID());
		HeritageServer.joinForTest(player);
		Kindling.equipped(player).setItem(0, new ItemStack(WorldHeart.ITEM));
		AbilityServer.pressButtonForTest(player);
		AbilityServer.selectForTest(player, 0);
		return player;
	}

	/** Another heritage has no way to let go of the cube. */
	@GameTest
	public void switchingHeritageLetsGoOfIt(GameTestHelper helper) {
		ServerPlayer player = wielder(helper);
		FrozenBoxes boxes = TimeFreeze.boxes(helper.getLevel());
		AbilityServer.inputForTest(player, 0, InputButton.USE, true, 0);
		helper.runAfterDelay(10, () -> {
			AbilityServer.inputForTest(player, 0, InputButton.USE, false, 0);
			check(helper, boxes.isSettled(player.getUUID()), "the cube did not stay");
			HeritageServer.setHeritageForTest(player, null);
			helper.runAfterDelay(2, () -> {
				check(helper, boxes.get(player.getUUID()) == null, "the cube is stuck");
				remove(helper, player);
				helper.succeed();
			});
		});
	}

	@GameTest
	public void holdingGrowsItAndLettingGoKeepsIt(GameTestHelper helper) {
		ServerPlayer player = wielder(helper);
		FrozenBoxes boxes = TimeFreeze.boxes(helper.getLevel());
		UUID id = player.getUUID();
		AbilityServer.inputForTest(player, 0, InputButton.USE, true, 0);
		check(helper, boxes.get(id) != null, "no cube after pressing use");
		double start = boxes.get(id).half();
		helper.runAfterDelay(10, () -> {
			check(helper, boxes.get(id).half() > start, "the cube did not grow");
			check(helper, !boxes.isSettled(id), "the cube settled while use is held");
			AbilityServer.inputForTest(player, 0, InputButton.USE, false, 0);
			FreezeBox box = boxes.get(id);
			check(helper, boxes.isSettled(id), "the cube did not stay");
			player.setYRot(90.0F);
			helper.runAfterDelay(5, () -> {
				check(helper, box.equals(boxes.get(id)), "the cube still followed the player");
				AbilityServer.pressButtonForTest(player);
				check(helper, box.equals(boxes.get(id)), "the cube went away with the awakening");
				AbilityServer.pressButtonForTest(player);
				AbilityServer.selectForTest(player, 0);
				AbilityServer.inputForTest(player, 0, InputButton.USE, true, 0);
				check(helper, !boxes.isSettled(id) && boxes.get(id).half() < box.half(), "use did not start over with a new cube");
				AbilityServer.inputForTest(player, 0, InputButton.USE, false, 0);
				check(helper, boxes.get(id) == null, "a quick click did not cancel");
				remove(helper, player);
				helper.succeed();
			});
		});
	}

	/** The destination starts on top of the cube. */
	@GameTest
	public void attackingAtOnceMovesNothing(GameTestHelper helper) {
		ServerPlayer player = wielder(helper);
		BlockPos block = BlockPos.containing(helper.relativeVec(player.getEyePosition().add(player.getLookAngle().scale(3.0))));
		helper.setBlock(block, Blocks.GOLD_BLOCK);
		AbilityServer.inputForTest(player, 0, InputButton.USE, true, 0);
		helper.runAfterDelay(8, () -> {
			AbilityServer.inputForTest(player, 0, InputButton.USE, false, 0);
			check(helper, TimeFreeze.boxes(helper.getLevel()).isSettled(player.getUUID()), "holding for 8 ticks counted as a click");
			AbilityServer.inputForTest(player, 0, InputButton.ATTACK, true, 0);
			check(helper, TimeFreeze.boxes(helper.getLevel()).get(player.getUUID()) == null, "the cube is still there");
			helper.assertBlockPresent(Blocks.GOLD_BLOCK, block);
			remove(helper, player);
			helper.succeed();
		});
	}

	@GameTest
	public void attackSwapsWithWhereThePlayerLooks(GameTestHelper helper) {
		ServerPlayer player = wielder(helper);
		// In front of the player, 1.5 blocks from the eyes, in the cube from the start.
		BlockPos block = BlockPos.containing(helper.relativeVec(player.getEyePosition().add(player.getLookAngle().scale(3.0))));
		helper.setBlock(block, Blocks.GOLD_BLOCK);
		AbilityServer.inputForTest(player, 0, InputButton.USE, true, 0);
		helper.runAfterDelay(8, () -> {
			AbilityServer.inputForTest(player, 0, InputButton.USE, false, 0);
			player.setXRot(-60.0F);
			AbilityServer.inputForTest(player, 0, InputButton.ATTACK, true, 0);
			helper.assertBlockNotPresent(Blocks.GOLD_BLOCK, block);
			check(helper, TimeFreeze.boxes(helper.getLevel()).get(player.getUUID()) == null, "the cube stayed after the swap");
			boolean found = BlockPos.betweenClosedStream(block.offset(-5, -5, -5), block.offset(5, 8, 5)).anyMatch(pos -> helper.getBlockState(pos).is(Blocks.GOLD_BLOCK));
			check(helper, found, "the gold block vanished");
			remove(helper, player);
			helper.succeed();
		});
	}
}

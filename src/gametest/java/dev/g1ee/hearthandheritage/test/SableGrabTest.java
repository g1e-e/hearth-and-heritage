package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.compat.SableSupport;
import dev.g1ee.hearthandheritage.worldheart.TimeGrab;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** The World Heart's grab on Sable's physics structures. Only loaded when Sable is there. */
final class SableGrabTest {
	private static final BlockPos CORNER = new BlockPos(-4, -50, 10);
	private static final Vec3 MIDDLE = new Vec3(0, -58, 14);

	private record Contents(int blocks, int diamonds, int emeralds, int cauldrons, int dropped) {
	}

	private SableGrabTest() {
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	/** The blocks of all structures around, by where Sable keeps them. */
	private static Map<BlockPos, BlockState> moving(ServerLevel level) {
		Map<BlockPos, BlockState> blocks = new HashMap<>();
		for (SubLevel structure : SableSupport.all(level)) {
			var plot = structure.getPlot().getBoundingBox();
			for (BlockPos pos : BlockPos.betweenClosed(plot.minX(), plot.minY(), plot.minZ(), plot.maxX(), plot.maxY(), plot.maxZ())) {
				if (!structure.isRemoved() && !level.getBlockState(pos).isAir()) {
					blocks.put(pos.immutable(), level.getBlockState(pos));
				}
			}
		}
		return blocks;
	}

	private static int structures(Level level) {
		return SableSupport.all(level).size();
	}

	private static Contents contents(ServerLevel level) {
		Map<BlockPos, BlockState> blocks = moving(level);
		for (BlockPos pos : BlockPos.betweenClosed(-45, -63, -31, 45, 0, 59)) {
			BlockState state = level.getBlockState(pos);
			if (!state.isAir()) {
				blocks.put(pos.immutable(), state);
			}
		}
		int diamonds = 0;
		int emeralds = 0;
		int cauldrons = 0;
		for (var block : blocks.entrySet()) {
			cauldrons += block.getValue().is(Blocks.WATER_CAULDRON) && block.getValue().getValue(LayeredCauldronBlock.LEVEL) == 2 ? 1 : 0;
			if (level.getBlockEntity(block.getKey()) instanceof Container items) {
				diamonds += items.countItem(Items.DIAMOND);
				emeralds += items.countItem(Items.EMERALD);
			}
		}
		int dropped = level.getEntitiesOfClass(ItemEntity.class, AABB.ofSize(MIDDLE, 90, 90, 90)).stream().mapToInt(item -> item.getItem().getCount()).sum();
		return new Contents(blocks.size(), diamonds, emeralds, cauldrons, dropped);
	}

	/** The client has the same blocks in its structures. */
	private static void checkSynced(ClientGameTestContext context, TestServerContext server) {
		context.waitTicks(10);
		Map<BlockPos, BlockState> there = server.computeOnServer(s -> moving(s.overworld()));
		long wrong = context.computeOnClient(client -> there.entrySet().stream().filter(block -> client.level.getBlockState(block.getKey()) != block.getValue()).count());
		check(wrong == 0, wrong + " of " + there.size() + " blocks look different");
	}

	private static Vec3 position(Level level) {
		var at = SableSupport.all(level).getFirst().logicalPose().position();
		return new Vec3(at.x(), at.y(), at.z());
	}

	static void run(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			var server = world.getServer();
			server.runCommand("gamerule spawn_mobs false");
			server.runCommand("time set 6000");
			server.runCommand("tp @a 0.5 -60 0.5 0 -10");
			ClientTimeGrabTest.giveWorldHeart(context, server);
			context.runOnClient(client -> client.options.hideGui = true);
			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				// It comes down on this, and ends up at an angle.
				level.setBlockAndUpdate(new BlockPos(-3, -60, 14), Blocks.STONE.defaultBlockState());
				for (BlockPos pos : BlockPos.betweenClosed(CORNER, CORNER.offset(8, 1, 8))) {
					level.setBlockAndUpdate(pos, Blocks.OAK_PLANKS.defaultBlockState());
				}
				level.setBlockAndUpdate(CORNER.offset(0, 2, 0), Blocks.CHEST.defaultBlockState());
				level.setBlockAndUpdate(CORNER.offset(8, 2, 8), Blocks.BARREL.defaultBlockState());
				level.setBlockAndUpdate(CORNER.offset(4, 2, 4), Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 2));
				((Container) level.getBlockEntity(CORNER.offset(0, 2, 0))).setItem(5, new ItemStack(Items.DIAMOND, 33));
				((Container) level.getBlockEntity(CORNER.offset(8, 2, 8))).setItem(3, new ItemStack(Items.EMERALD, 17));
			});
			context.waitTicks(20);
			Contents before = server.computeOnServer(s -> contents(s.overworld()));
			server.runCommand("sable assemble area -4 -50 10 4 -48 18");
			context.waitTicks(8);

			// In the middle of its fall.
			ClientTimeGrabTest.hold(server, new Vec3(0.5, -50.0, 14.5), 8.0);
			context.waitTicks(8);
			Vec3 falling = server.computeOnServer(s -> position(s.overworld()));
			Path first = context.takeScreenshot("sable_frozen_1");
			context.waitTicks(30);
			int different = ClientTimeGrabTest.differentPixels(first, context.takeScreenshot("sable_frozen_2"));
			Vec3 still = server.computeOnServer(s -> position(s.overworld()));
			HearthAndHeritage.LOGGER.info("Structure stopped at {}, later {}", falling, still);
			check(still.equals(falling) && falling.y > -54, "it was at " + falling + " and is at " + still);
			check(different == 0, different + " pixels of the structure still move");
			server.runOnServer(s -> TimeGrab.cancel(s.getPlayerList().getPlayers().getFirst()));
			context.waitTicks(80);
			int whole = server.computeOnServer(s -> moving(s.overworld()).size());
			HearthAndHeritage.LOGGER.info("Structure of {}, {}, landed at {}", whole, before, server.computeOnServer(s -> position(s.overworld())));
			check(server.computeOnServer(s -> position(s.overworld())).y < falling.y - 3, "it stays in the air");
			check(whole == 165, "assembled " + whole + " blocks");
			check(before.diamonds() == 33 && before.emeralds() == 17 && before.cauldrons() == 1, "set up wrong: " + before);
			Contents assembled = server.computeOnServer(s -> contents(s.overworld()));
			check(assembled.equals(before), "counted wrong once assembled: " + before + ", " + assembled);
			context.takeScreenshot("sable_before");

			// A bite out of it: the rest stays a structure.
			ClientTimeGrabTest.hold(server, new Vec3(-3.0, -57.0, 11.0), 3.5);
			context.waitTicks(5);
			ClientTimeGrabTest.swap(server, new BlockPos(0, 12, 0));
			context.waitTicks(30);
			int rest = server.computeOnServer(s -> moving(s.overworld()).size());
			Contents bite = server.computeOnServer(s -> contents(s.overworld()));
			HearthAndHeritage.LOGGER.info("Structure after a bite: {}, {}", rest, bite);
			context.takeScreenshot("sable_bite");
			check(rest > 60 && rest < whole, "a small cube left " + rest + " of " + whole);
			check(bite.equals(before), "had " + before + ", now " + bite);
			checkSynced(context, server);

			// All that is left: it goes in one piece, and falls down again over there.
			Vec3 from = server.computeOnServer(s -> position(s.overworld()));
			ClientTimeGrabTest.hold(server, new Vec3(0.5, -52.5, 14.5), 7.4);
			context.waitTicks(5);
			ClientTimeGrabTest.swap(server, new BlockPos(16, 6, 4));
			context.waitTicks(3);
			Vec3 to = server.computeOnServer(s -> position(s.overworld()));
			Vec3 seen = context.computeOnClient(client -> position(client.level));
			HearthAndHeritage.LOGGER.info("Structure went from {} to {}, seen at {}", from, to, seen);
			context.takeScreenshot("sable_moved");
			check(to.distanceTo(from.add(16, 6, 4)) < 1.5, "it went from " + from + " to " + to);
			check(seen.distanceTo(to) < 1.5, "the client has it at " + seen);
			context.waitTicks(40);
			context.takeScreenshot("sable_after");
			Contents after = server.computeOnServer(s -> contents(s.overworld()));
			check(server.computeOnServer(s -> moving(s.overworld()).size()) == rest, "it lost blocks on the way");
			check(after.equals(before), "had " + before + ", now " + after);
			checkSynced(context, server);
			context.runOnClient(client -> client.options.hideGui = false);
		}
	}
}

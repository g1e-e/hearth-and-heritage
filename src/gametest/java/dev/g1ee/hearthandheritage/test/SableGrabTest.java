package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.compat.SableSupport;
import dev.g1ee.hearthandheritage.worldheart.TimeGrab;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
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
import java.util.List;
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
		return moving(level, SableSupport.all(level));
	}

	private static Map<BlockPos, BlockState> moving(ServerLevel level, List<SubLevel> structures) {
		Map<BlockPos, BlockState> blocks = new HashMap<>();
		for (SubLevel structure : structures) {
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

	/** Where the chest is seen, which is in the piece that is cut out. */
	private static Vec3 corner(Level level) {
		for (SubLevel structure : SableSupport.all(level)) {
			var plot = structure.getPlot().getBoundingBox();
			for (BlockPos pos : BlockPos.betweenClosed(plot.minX(), plot.minY(), plot.minZ(), plot.maxX(), plot.maxY(), plot.maxZ())) {
				if (level.getBlockState(pos).is(Blocks.CHEST)) {
					return structure.logicalPose().transformPosition(Vec3.atCenterOf(pos));
				}
			}
		}
		throw new AssertionError("no chest in any structure");
	}

	private static Contents contents(ServerLevel level) {
		Map<BlockPos, BlockState> blocks = moving(level);
		for (BlockPos pos : BlockPos.betweenClosed(-45, -64, -31, 45, 0, 59)) {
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
		return position(SableSupport.all(level).getFirst());
	}

	private static Vec3 position(SubLevel structure) {
		var at = structure.logicalPose().position();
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
				// Its texture moves, and is not where the world has it.
				BlockPos.betweenClosed(CORNER.offset(2, 0, 0), CORNER.offset(6, 0, 2)).forEach(pos -> level.setBlockAndUpdate(pos, Blocks.MAGMA_BLOCK.defaultBlockState()));
				level.setBlockAndUpdate(CORNER.offset(0, 2, 0), Blocks.CHEST.defaultBlockState());
				level.setBlockAndUpdate(CORNER.offset(8, 2, 8), Blocks.BARREL.defaultBlockState());
				level.setBlockAndUpdate(CORNER.offset(4, 2, 4), Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 2));
				((Container) level.getBlockEntity(CORNER.offset(0, 2, 0))).setItem(5, new ItemStack(Items.DIAMOND, 33));
				((Container) level.getBlockEntity(CORNER.offset(8, 2, 8))).setItem(3, new ItemStack(Items.EMERALD, 17));
			});
			context.waitTicks(20);
			// The sky a wither darkened in an earlier test clears up slowly, also in a new world.
			context.waitFor(client -> client.gameRenderer.getBossOverlayWorldDarkening(1.0F) <= 0.0F);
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

			// A bite out of it: both the piece and the rest are structures.
			Vec3i away = new Vec3i(-16, 12, 0);
			ClientTimeGrabTest.hold(server, new Vec3(-3.0, -56.4, 10.9), 3.5);
			context.waitTicks(5);
			Vec3 uncut = server.computeOnServer(s -> corner(s.overworld()));
			ClientTimeGrabTest.swap(server, new BlockPos(away));
			context.waitTicks(2);
			context.takeScreenshot("sable_cut");
			Vec3 cut = server.computeOnServer(s -> corner(s.overworld()));
			Vec3 cutSeen = context.computeOnClient(client -> corner(client.level));
			HearthAndHeritage.LOGGER.info("Structure cut: the chest went from {} to {}, seen at {}", uncut, cut, cutSeen);
			check(server.computeOnServer(s -> structures(s.overworld())) == 2, "there are " + server.computeOnServer(s -> structures(s.overworld())) + " structures after the cut");
			check(cut.distanceTo(uncut.add(Vec3.atLowerCornerOf(away))) < 0.7, "the piece went from " + uncut + " to " + cut);
			check(cutSeen.distanceTo(cut) < 0.7, "the client has the piece at " + cutSeen);
			context.waitTicks(40);
			Vec3 fallen = server.computeOnServer(s -> corner(s.overworld()));
			check(fallen.y < cut.y - 8, "the piece hangs in the air at " + fallen);
			int all = server.computeOnServer(s -> moving(s.overworld()).size());
			int rest = server.computeOnServer(s -> moving(s.overworld(), List.of(SableSupport.all(s.overworld()).getFirst())).size());
			Contents bite = server.computeOnServer(s -> contents(s.overworld()));
			HearthAndHeritage.LOGGER.info("Structure after a bite: {} of {}, {}, the piece fell to {}", rest, all, bite, fallen);
			context.takeScreenshot("sable_bite");
			check(all == whole, "of " + whole + " blocks, " + all + " still belong to a structure");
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
			check(server.computeOnServer(s -> moving(s.overworld()).size()) == all, "it lost blocks on the way");
			check(after.equals(before), "had " + before + ", now " + after);
			checkSynced(context, server);

			// A comb with a torch on it. Without its back it falls into 15 pieces, more than Sable can take at once by itself.
			BlockPos comb = new BlockPos(-24, -60, 28);
			server.runOnServer(s -> {
				for (int i = 0; i < 29; i++) {
					s.overworld().setBlockAndUpdate(comb.offset(i, 4, 0), Blocks.STONE.defaultBlockState());
					if (i % 2 == 0) {
						s.overworld().setBlockAndUpdate(comb.offset(i, 3, 0), Blocks.STONE.defaultBlockState());
						s.overworld().setBlockAndUpdate(comb.offset(i, 2, 0), Blocks.STONE.defaultBlockState());
					}
				}
				s.overworld().setBlockAndUpdate(comb.offset(14, 5, 0), Blocks.TORCH.defaultBlockState());
			});
			Contents whole2 = server.computeOnServer(s -> contents(s.overworld()));
			int others = server.computeOnServer(s -> structures(s.overworld()));
			server.runCommand("sable assemble area -24 -58 28 4 -55 28");
			context.waitTicks(1);
			ClientTimeGrabTest.hold(server, Vec3.atCenterOf(comb.offset(14, 14, 0)).add(0, 3.6, 0), 14.4);
			context.waitTicks(3);
			ClientTimeGrabTest.swap(server, new BlockPos(0, 6, 0));
			context.waitTicks(25);
			int pieces = server.computeOnServer(s -> structures(s.overworld())) - others;
			Contents combed = server.computeOnServer(s -> contents(s.overworld()));
			HearthAndHeritage.LOGGER.info("Structure of a comb: {} pieces, {} and then {}", pieces, whole2, combed);
			context.takeScreenshot("sable_comb");
			check(pieces == 16, "the comb is in " + pieces + " pieces");
			check(combed.equals(whole2), "had " + whole2 + ", now " + combed);

			// All but the torch: Sable would delete what is left.
			server.runCommand("setblock 20 -58 28 stone");
			server.runCommand("setblock 20 -57 28 torch");
			context.waitTicks(2);
			whole2 = server.computeOnServer(s -> contents(s.overworld()));
			server.runCommand("sable assemble area 20 -58 28 20 -57 28");
			context.waitTicks(1);
			ClientTimeGrabTest.hold(server, new Vec3(20.5, -58.5, 28.5), 1.2);
			context.waitTicks(3);
			ClientTimeGrabTest.swap(server, new BlockPos(6, 4, 0));
			context.waitTicks(10);
			combed = server.computeOnServer(s -> contents(s.overworld()));
			// It is in the air now, so it may have dropped.
			check(combed.blocks() + combed.dropped() == whole2.blocks() + whole2.dropped(), "had " + whole2 + ", now " + combed);
			context.runOnClient(client -> client.options.hideGui = false);
		}
	}
}

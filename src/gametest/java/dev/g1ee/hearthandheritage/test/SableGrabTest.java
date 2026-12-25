package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.worldheart.FlyingBlocks;
import dev.g1ee.hearthandheritage.compat.MovingBlocks;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.worldheart.GrabServer;
import dev.g1ee.hearthandheritage.worldheart.WorldHeart;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** The World Heart's grab on Sable's physics structures. Only loaded when Sable is there. */
final class SableGrabTest {
	private static final BlockPos CORNER = new BlockPos(-4, -57, 10);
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
		MovingBlocks.find(level, MIDDLE, 45, found -> {
			if (found.stored() != null) {
				blocks.put(found.stored(), found.state());
			}
		});
		return blocks;
	}

	private static int structures(Level level) {
		int count = 0;
		for (var ignored : SableCompanion.INSTANCE.getAllIntersecting(level, new BoundingBox3d(AABB.ofSize(MIDDLE, 90, 90, 90)))) {
			count++;
		}
		return count;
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

	private static float[] aim(ServerPlayer player, Vec3 at) {
		Vec3 to = at.subtract(player.getEyePosition());
		return new float[]{(float) Math.toDegrees(Math.atan2(-to.x, to.z)), (float) -Math.toDegrees(Math.atan2(to.y, to.horizontalDistance()))};
	}

	/** Looks at a block that belongs to a structure, the closest one. */
	private static float[] lookAtStructure(ClientGameTestContext context, TestServerContext server) {
		float[] aim = server.computeOnServer(s -> {
			ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
			Vec3 at = moving(s.overworld()).keySet().stream().map(pos -> MovingBlocks.toWorld(s.overworld(), Vec3.atCenterOf(pos)))
					.min((a, b) -> Double.compare(a.distanceToSqr(player.getEyePosition()), b.distanceToSqr(player.getEyePosition()))).orElseThrow();
			return aim(player, at);
		});
		context.getInput().lookAt(aim[0], aim[1]);
		context.waitTicks(5);
		return aim;
	}

	private static void release(ClientGameTestContext context) {
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(50);
		context.waitFor(client -> FlyingBlocks.count() == 0);
	}

	static void run(ClientGameTestContext context) {
		double maxRadius = HearthConfig.grab().maxPullRadius;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			var server = world.getServer();
			server.runCommand("gamerule spawn_mobs false");
			server.runCommand("time set 6000");
			server.runCommand("tp @a 0.5 -60 0.5 0 0");
			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				Kindling.addOwnerForTest(player.getUUID());
				HeritageServer.setHeritageForTest(player, Kindling.ID);
				Kindling.equipped(player).setItem(0, new ItemStack(WorldHeart.ITEM));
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
			server.runCommand("sable assemble area -4 -57 10 4 -55 18");
			context.waitTicks(80);
			int whole = server.computeOnServer(s -> moving(s.overworld()).size());
			HearthAndHeritage.LOGGER.info("Structure of {}, {}", whole, before);
			check(whole == 165, "assembled " + whole + " blocks");
			check(before.diamonds() == 33 && before.emeralds() == 17 && before.cauldrons() == 1, "set up wrong: " + before);
			Contents assembled = server.computeOnServer(s -> contents(s.overworld()));
			check(assembled.equals(before), "counted wrong once assembled: " + before + ", " + assembled);
			context.getInput().pressKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
			context.waitFor(client -> ClientAbilities.awakening() != null);
			lookAtStructure(context, server);
			context.takeScreenshot("sable_before");

			// A bite out of it: the rest stays a structure.
			server.runOnServer(s -> HearthConfig.grab().maxPullRadius = 2.0);
			context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.waitTicks(4);
			check(server.computeOnServer(s -> GrabServer.heldBlocks(s.getPlayerList().getPlayers().getFirst())) > 0, "could not grab a structure");
			release(context);
			int rest = server.computeOnServer(s -> moving(s.overworld()).size());
			Contents bite = server.computeOnServer(s -> contents(s.overworld()));
			HearthAndHeritage.LOGGER.info("Structure after a bite: {}, {}", rest, bite);
			context.takeScreenshot("sable_bite");
			check(rest > 60 && rest < whole, "a small grab left " + rest + " of " + whole);
			check(bite.equals(before), "had " + before + ", now " + bite);
			checkSynced(context, server);

			// All of it, with whatever broke off.
			server.runOnServer(s -> HearthConfig.grab().maxPullRadius = 16.0);
			for (int pull = 0; pull < 5 && server.computeOnServer(s -> !moving(s.overworld()).isEmpty()); pull++) {
				float[] aim = lookAtStructure(context, server);
				context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
				for (int i = 1; i <= 40; i++) {
					context.getInput().lookAt(aim[0], aim[1] - i * 0.4F);
					context.waitTick();
				}
				context.takeScreenshot("sable_pulled");
				release(context);
				HearthAndHeritage.LOGGER.info("Structure after another pull: {}", server.computeOnServer(s -> moving(s.overworld()).size()).intValue());
			}
			context.waitTicks(10);
			context.takeScreenshot("sable_after");
			Contents after = server.computeOnServer(s -> contents(s.overworld()));
			HearthAndHeritage.LOGGER.info("Structure after: {}", after);
			check(server.computeOnServer(s -> structures(s.overworld())) == 0, "there is still a structure");
			check(context.computeOnClient(client -> structures(client.level)) == 0, "the client still has a structure");
			check(after.equals(before), "had " + before + ", now " + after);
		} finally {
			HearthConfig.grab().maxPullRadius = maxRadius;
		}
	}
}

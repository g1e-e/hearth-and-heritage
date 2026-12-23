package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.worldheart.GrabServer;
import dev.g1ee.hearthandheritage.worldheart.WorldHeart;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.glfw.GLFW;

import java.util.Objects;

/** The World Heart's grab with real clicks, aim and scrolling, on a superflat world. */
public final class ClientGrabTest implements FabricClientGameTest {
	private static final TagKey<Block> GROUND = TagKey.create(Registries.BLOCK, HearthAndHeritage.id("world_heart_ground"));
	private static final BlockPos CHEST = new BlockPos(3, -60, 10);

	private record Count(int ground, int bedrock, int raised) {
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	private static ServerPlayer player(MinecraftServer server) {
		return server.getPlayerList().getPlayers().getFirst();
	}

	private static double distance(TestServerContext server) {
		return server.computeOnServer(s -> GrabServer.distance(player(s)));
	}

	/** Everything the grabs below can reach. */
	private static Count count(TestServerContext server) {
		return server.computeOnServer(s -> {
			ServerLevel level = s.overworld();
			int ground = 0;
			int bedrock = 0;
			int raised = 0;
			for (BlockPos pos : BlockPos.betweenClosed(-60, -64, -60, 60, 0, 140)) {
				var state = level.getBlockState(pos);
				if (state.is(GROUND)) {
					ground++;
					raised += pos.getY() >= -60 ? 1 : 0;
				} else if (state.is(Blocks.BEDROCK)) {
					bedrock++;
				}
			}
			return new Count(ground, bedrock, raised);
		});
	}

	private static float health(TestServerContext server, EntityType<? extends LivingEntity> type) {
		return server.computeOnServer(s -> {
			var found = s.overworld().getEntities(type, entity -> entity.isAlive());
			return found.isEmpty() ? 0.0F : found.getFirst().getHealth();
		});
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		// The grab stops at the edge of the simulated world, so that has to be past its reach.
		int[] distances = context.computeOnClient(client -> {
			int[] old = {client.options.renderDistance().get(), client.options.simulationDistance().get()};
			client.options.renderDistance().set(10);
			client.options.simulationDistance().set(10);
			return old;
		});
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			run(context, world);
		} finally {
			context.runOnClient(client -> {
				client.options.renderDistance().set(distances[0]);
				client.options.simulationDistance().set(distances[1]);
			});
		}
	}

	private static void run(ClientGameTestContext context, TestSingleplayerContext world) {
		var server = world.getServer();
		server.runCommand("gamerule spawn_mobs false");
		server.runCommand("time set 6000");
		server.runCommand("tp @a 0.5 -60 0.5 0 12");
		server.runCommand("setblock 3 -60 10 chest{Items:[{Slot:0b,id:\"minecraft:diamond\",count:3}]}");
		// Right beside where the ground is grabbed, and far out where it launches.
		server.runCommand("summon cow 1.5 -60 8.5 {NoAI:1b}");
		server.runCommand("summon iron_golem 0.5 -59 60.5 {NoAI:1b,NoGravity:1b}");
		server.runOnServer(s -> {
			ServerPlayer player = player(s);
			Kindling.addOwnerForTest(player.getUUID());
			HeritageServer.setHeritageForTest(player, Kindling.ID);
			Kindling.equipped(player).setItem(0, new ItemStack(WorldHeart.ITEM));
		});
		for (int i = 0; i < 100 && !server.computeOnServer(s -> s.overworld().shouldTickBlocksAt(new BlockPos(0, 0, 130))); i++) {
			context.waitTicks(10);
		}
		check(server.computeOnServer(s -> s.overworld().shouldTickBlocksAt(new BlockPos(0, 0, 130))), "the far chunks did not load");
		world.getClientLevel().waitForChunksRender(false);
		context.waitTicks(20);
		Count before = count(server);
		float cow = health(server, EntityType.COW);
		float golem = health(server, EntityType.IRON_GOLEM);
		context.getInput().pressKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
		context.waitFor(client -> ClientAbilities.awakening() != null);

		// Hold, and lift the aim off the ground to just above the horizon.
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitFor(client -> ClientAbilities.isCaptured(dev.g1ee.hearthandheritage.ability.input.InputButton.ATTACK));
		context.waitTick();
		double start = distance(server);
		check(start > 5.0 && start < 12.0, "grabbed at " + start);
		for (int i = 1; i <= 19; i++) {
			context.getInput().lookAt(0.0F, 12.0F - i * 0.7F);
			context.waitTick();
		}
		double[] out = new double[5];
		out[1] = distance(server) - start;
		check(health(server, EntityType.COW) == cow, "slowly moving terrain hurt a cow");
		for (int second = 2; second <= 4; second++) {
			context.waitTicks(20);
			out[second] = distance(server) - start;
		}
		context.waitTicks(10);
		HearthAndHeritage.LOGGER.info("Grab moved out: {} {} {} {}", out[1], out[2], out[3], out[4]);
		check(out[1] > 0.0 && out[1] < 1.0, "moved out " + out[1] + " in the first second");
		check(out[2] > 2.0 && out[2] < 4.0, "moved out " + out[2] + " in two seconds");
		check(out[3] > 14.0 && out[3] < 27.0, "moved out " + out[3] + " in three seconds");
		double reach = HearthConfig.grab().reach;
		check(Math.abs(distance(server) - reach) < 0.01, "stopped at " + distance(server) + " instead of " + reach);
		check(health(server, EntityType.IRON_GOLEM) < golem, "the launch did not hurt what was in its way");

		// The wheel changes the size instead of the slot. Then let go: nothing moves any more.
		context.getInput().scroll(1);
		context.waitTicks(3);
		context.takeScreenshot("grab_spike");
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(50);
		check(distance(server) < 0.0, "letting go did not end the grab");
		Count after = count(server);
		HearthAndHeritage.LOGGER.info("Grab blocks: {} then {}", before, after);
		check(after.raised() > 300, "only " + after.raised() + " blocks raised");
		check(after.ground() == before.ground(), "ground went from " + before.ground() + " to " + after.ground() + " blocks");
		check(after.bedrock() == before.bedrock(), "bedrock moved");
		check(server.computeOnServer(s -> s.overworld().getBlockState(CHEST).is(Blocks.CHEST)
				&& !s.overworld().getBlockState(CHEST.below()).isAir()), "the chest or the ground under it moved");
		context.getInput().lookAt(0.0F, 0.0F);
		context.waitTicks(20);
		check(count(server).equals(after), "terrain kept moving after letting go");

		// Another pull right beside the first adds to it and digs none of it up.
		context.getInput().lookAt(-12.0F, 12.0F);
		context.waitTicks(3);
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(4);
		check(distance(server) > 0.0, "the second grab did not start");
		for (int i = 1; i <= 20; i++) {
			context.getInput().lookAt(-12.0F, 12.0F - i * 2.0F);
			context.waitTick();
		}
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(50);
		Count second = count(server);
		check(second.ground() == before.ground(), "the second grab changed the amount of ground");
		check(second.raised() > after.raised() + 20, "raised went from " + after.raised() + " to " + second.raised());

		// Buildings are not ground.
		server.runCommand("fill -40 -60 -8 -20 -50 -8 oak_planks");
		context.getInput().lookAt(105.0F, 0.0F);
		context.waitTicks(5);
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
		check(distance(server) < 0.0, "grabbed a wooden wall");
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
	}
}

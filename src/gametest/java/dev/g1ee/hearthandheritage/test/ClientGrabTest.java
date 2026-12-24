package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.worldheart.FlyingBlocks;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** The World Heart's grab with real clicks, aim and scrolling, on a superflat world. */
public final class ClientGrabTest implements FabricClientGameTest {
	/** Where the things with contents, text or a level start out. */
	private static final List<BlockPos> THINGS = List.of(new BlockPos(4, -60, 6), new BlockPos(5, -60, 6), new BlockPos(7, -59, 11),
			new BlockPos(5, -60, 8), new BlockPos(4, -59, 12), new BlockPos(7, -57, 12), new BlockPos(-4, -60, 7));

	/** On the way of the launch, far out of reach of where it starts. */
	private static final BlockPos ON_THE_WAY = new BlockPos(0, -61, 26);

	/** The most blocks one can fly in a tick, before the launch and during it. */
	private static final double SLOW_FLIGHT = 4.0;
	private static final double FAST_FLIGHT = 20.0;

	/** @param blocks everything but bedrock and air */
	private record Count(int blocks, int bedrock, int raised) {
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
			int blocks = 0;
			int bedrock = 0;
			int raised = 0;
			for (BlockPos pos : BlockPos.betweenClosed(-60, -64, -60, 60, 0, 140)) {
				var state = level.getBlockState(pos);
				if (!state.isAir() && !state.is(Blocks.BEDROCK)) {
					blocks++;
					raised += pos.getY() >= -60 ? 1 : 0;
				} else if (state.is(Blocks.BEDROCK)) {
					bedrock++;
				}
			}
			return new Count(blocks, bedrock, raised);
		});
	}

	/** Everything placed with contents, text or a level is still somewhere in the world with all of it, exactly once. */
	private static void checkSaved(TestServerContext server) {
		List<String> found = server.computeOnServer(s -> {
			List<String> things = new ArrayList<>();
			for (BlockPos pos : BlockPos.betweenClosed(-60, -64, -60, 60, 0, 140)) {
				var state = s.overworld().getBlockState(pos);
				if (state.is(Blocks.WATER_CAULDRON)) {
					things.add("cauldron " + state.getValue(LayeredCauldronBlock.LEVEL));
				} else if (state.is(Blocks.TORCH) || state.is(Blocks.ANVIL)) {
					things.add(state.is(Blocks.TORCH) ? "torch" : "anvil");
				}
				var entity = s.overworld().getBlockEntity(pos);
				if (entity instanceof Container container) {
					for (int i = 0; i < container.getContainerSize(); i++) {
						ItemStack stack = container.getItem(i);
						if (!stack.isEmpty()) {
							things.add(i + " " + stack.getCount() + " " + stack.getItem());
						}
					}
				} else if (entity instanceof SignBlockEntity sign) {
					things.add("sign " + sign.getFrontText().getMessage(0, false).getString());
				}
			}
			things.sort(null);
			return things;
		});
		List<String> expected = List.of("0 3 minecraft:diamond", "1 5 minecraft:coal", "4 7 minecraft:emerald", "anvil", "cauldron 2", "sign hearth", "torch");
		check(found.equals(expected), "saved " + found + " instead of " + expected);
	}

	/** Once everything has landed, the player sees exactly the world the server has. */
	private static void checkSeen(ClientGameTestContext context, TestServerContext server) {
		context.waitFor(client -> FlyingBlocks.count() == 0);
		context.waitTicks(3);
		List<BlockState> there = server.computeOnServer(s -> states(s.overworld()));
		List<BlockState> seen = context.computeOnClient(client -> states(client.level));
		int wrong = 0;
		for (int i = 0; i < there.size(); i++) {
			wrong += there.get(i) == seen.get(i) ? 0 : 1;
		}
		check(wrong == 0, wrong + " blocks look different from what they are");
		check(context.computeOnClient(client -> BlockPos.betweenClosedStream(-30, -64, -10, 30, -30, 135).anyMatch(
				pos -> client.level.getBlockEntity(pos) instanceof SignBlockEntity sign && sign.getFrontText().getMessage(0, false).getString().equals("hearth"))),
				"the sign looks blank");
	}

	/** Follows every block in the air from tick to tick. */
	private static final class Flights {
		private Map<Object, Vec3> before = Map.of();
		/** Where the player could see a block one tick ago. */
		private Set<BlockPos> solid = Set.of();

		/** Waits a tick. No block may jump, or show up where there was none. */
		void tick(ClientGameTestContext context, double furthest) {
			solid = context.computeOnClient(client -> BlockPos.betweenClosedStream(-20, -64, -10, 20, -40, 135)
					.filter(pos -> !client.level.getBlockState(pos).isAir()).map(BlockPos::immutable).collect(Collectors.toSet()));
			context.waitTick();
			Map<Object, Vec3> now = context.computeOnClient(client -> FlyingBlocks.positionsForTest());
			now.forEach((block, at) -> {
				Vec3 last = before.get(block);
				if (last != null) {
					check(last.distanceTo(at) <= furthest, "a flying block jumped from " + last + " to " + at);
				} else {
					// It may also have landed there and left again within this tick.
					check(BlockPos.betweenClosedStream(AABB.unitCubeFromLowerCorner(at).inflate(1.0)).anyMatch(solid::contains)
							|| now.entrySet().stream().anyMatch(other -> before.containsKey(other.getKey()) && other.getValue().distanceTo(at) < 1.0), "a block came out of thin air at " + at);
				}
			});
			before = now;
		}
	}

	private static List<BlockState> states(Level level) {
		return BlockPos.betweenClosedStream(-30, -64, -10, 30, -30, 135).map(level::getBlockState).toList();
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
		// Things with contents, text or a level, some on a small wooden house, all within what the grab digs up.
		server.runCommand("fill 5 -60 10 9 -58 14 oak_planks hollow");
		server.runCommand("setblock 4 -60 6 chest[type=left]{Items:[{Slot:0b,id:\"minecraft:diamond\",count:3}]}");
		server.runCommand("setblock 5 -60 6 chest[type=right]{Items:[{Slot:4b,id:\"minecraft:emerald\",count:7}]}");
		server.runCommand("setblock 7 -59 11 furnace{Items:[{Slot:1b,id:\"minecraft:coal\",count:5}]}");
		server.runCommand("setblock 5 -60 8 water_cauldron[level=2]");
		server.runCommand("setblock 4 -59 12 oak_wall_sign[facing=west]{front_text:{messages:[\"hearth\",\"\",\"\",\"\"]}}");
		server.runCommand("setblock 7 -57 12 torch");
		server.runCommand("setblock -4 -60 7 anvil");
		server.runCommand("setblock 0 -61 26 gold_block");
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
		Map<BlockPos, BlockState> things = server.computeOnServer(s -> THINGS.stream().collect(Collectors.toMap(pos -> pos, pos -> s.overworld().getBlockState(pos))));
		float cow = health(server, EntityType.COW);
		float golem = health(server, EntityType.IRON_GOLEM);
		context.getInput().pressKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
		context.waitFor(client -> ClientAbilities.awakening() != null);

		context.getInput().lookAt(-35.0F, 15.0F);
		context.waitTicks(3);
		context.takeScreenshot("grab_house_before");
		context.getInput().lookAt(0.0F, 12.0F);
		context.waitTicks(3);

		// Hold, and lift the aim off the ground to just above the horizon.
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitFor(client -> ClientAbilities.isCaptured(dev.g1ee.hearthandheritage.ability.input.InputButton.ATTACK));
		context.waitTick();
		double start = distance(server);
		check(start > 5.0 && start < 12.0, "grabbed at " + start);
		Flights flights = new Flights();
		for (int i = 1; i <= 19; i++) {
			context.getInput().lookAt(0.0F, 12.0F - i * 0.7F);
			flights.tick(context, SLOW_FLIGHT);
		}
		check(context.computeOnClient(client -> FlyingBlocks.count()) > 0, "no blocks are seen moving");
		double[] out = new double[5];
		out[1] = distance(server) - start;
		check(health(server, EntityType.COW) == cow, "slowly moving terrain hurt a cow");
		for (int second = 2; second <= 4; second++) {
			for (int i = 0; i < 20; i++) {
				flights.tick(context, second == 2 ? SLOW_FLIGHT : FAST_FLIGHT);
			}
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
		check(after.blocks() == before.blocks(), "ground went from " + before.blocks() + " to " + after.blocks() + " blocks");
		check(after.bedrock() == before.bedrock(), "bedrock moved");
		for (BlockPos pos : THINGS) {
			boolean moved = server.computeOnServer(s -> s.overworld().getBlockState(pos) != things.get(pos)); // terrain may stand there now
			check(moved, "still at " + pos.toShortString() + ": " + things.get(pos));
		}
		check(server.computeOnServer(s -> !s.overworld().getBlockState(ON_THE_WAY).is(Blocks.GOLD_BLOCK)), "did not drag in what it passed");
		check(server.computeOnServer(s -> BlockPos.betweenClosedStream(-20, -64, 0, 20, 0, 140).anyMatch(pos -> s.overworld().getBlockState(pos).is(Blocks.GOLD_BLOCK))),
				"lost what it dragged in on the way");
		check(server.computeOnServer(s -> BlockPos.betweenClosedStream(-6, -62, 120, 6, -40, 135).anyMatch(pos -> pos.getY() > -61 && !s.overworld().getBlockState(pos).isAir())),
				"the spike does not reach all the way out");
		checkSaved(server);
		checkSeen(context, server);
		context.getInput().lookAt(-35.0F, 15.0F);
		context.waitTicks(20);
		context.takeScreenshot("grab_house_after");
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
		check(second.blocks() == before.blocks(), "the second grab changed the amount of ground");
		checkSeen(context, server);
		check(second.raised() > after.raised() + 20, "raised went from " + after.raised() + " to " + second.raised());

		// Bedrock is the one thing that cannot be grabbed.
		checkSaved(server);
		server.runCommand("fill -40 -60 -8 -20 -50 -8 bedrock");
		context.getInput().lookAt(105.0F, 0.0F);
		context.waitTicks(5);
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
		check(distance(server) < 0.0, "grabbed bedrock");
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
	}
}

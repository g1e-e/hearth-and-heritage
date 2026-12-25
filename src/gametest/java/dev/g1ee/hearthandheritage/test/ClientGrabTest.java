package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.input.InputButton;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.worldheart.StretchSteps;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.network.GrabCameraPayload;
import dev.g1ee.hearthandheritage.worldheart.GrabServer;
import dev.g1ee.hearthandheritage.worldheart.WorldHeart;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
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

	/** The most blocks one can fly in a tick: held near the player, and going far out. */
	private static final double SLOW_FLIGHT = 6.0;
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

	private static Vec3 center(TestServerContext server) {
		return server.computeOnServer(s -> GrabServer.center(player(s)));
	}

	/** From where the player looks to the center. */
	private static double distance(TestServerContext server) {
		return server.computeOnServer(s -> GrabServer.center(player(s)).distanceTo(GrabServer.eye(player(s))));
	}

	private static int held(TestServerContext server) {
		return server.computeOnServer(s -> GrabServer.heldBlocks(player(s)));
	}

	private static void hold(ClientGameTestContext context) {
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitFor(client -> ClientAbilities.isCaptured(InputButton.ATTACK));
		context.waitTicks(2);
	}

	private static void look(ClientGameTestContext context, float yaw, float pitch) {
		context.getInput().lookAt(yaw, pitch);
		context.waitTicks(3);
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
		context.waitFor(client -> StretchSteps.count() == 0);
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
		private Map<Object, Vec3> before;
		/** Where the player could see a block one tick ago. */
		private Set<BlockPos> solid = Set.of();

		Flights(ClientGameTestContext context) {
			before = context.computeOnClient(client -> StretchSteps.positionsForTest());
		}

		/** Waits a tick. No block may jump, or show up where there was none. */
		void tick(ClientGameTestContext context, double furthest) {
			solid = context.computeOnClient(client -> BlockPos.betweenClosedStream(-20, -64, -10, 20, -40, 135)
					.filter(pos -> !client.level.getBlockState(pos).isAir()).map(BlockPos::immutable).collect(Collectors.toSet()));
			context.waitTick();
			Map<Object, Vec3> now = context.computeOnClient(client -> StretchSteps.positionsForTest());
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
		double maxRadius = HearthConfig.grab().maxPullRadius;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			run(context, world);
		} finally {
			HearthConfig.grab().maxPullRadius = maxRadius;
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
		// Right beside where the ground is grabbed, and far out where it goes.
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

		// It gathers what is around the spot, up to as much as it can hold, and then stays as it is.
		int most = HearthConfig.grab().maxBlocks(8.0);
		hold(context);
		check(distance(server) > 4.0 && distance(server) < 12.0, "grabbed at " + distance(server));
		Flights flights = new Flights(context);
		for (int i = 0; i < 40; i++) {
			flights.tick(context, SLOW_FLIGHT);
		}
		// The ground is only three blocks thick here, so it can run out of it before it is full.
		check(held(server) > most * 0.9 && held(server) <= most, "holds " + held(server) + " of " + most);
		check(health(server, EntityType.COW) == cow, "gathering hurt a cow");
		context.waitTicks(20);
		context.takeScreenshot("grab_held");
		Count still = count(server);
		Vec3 rest = center(server);
		context.waitTicks(40);
		check(count(server).equals(still) && center(server).distanceTo(rest) < 0.01,
				"it kept digging although nothing moved: from " + rest + " to " + center(server) + ", " + still + " to " + count(server));

		// With nothing to look at it moves away at a steady speed, up to its range.
		flights = new Flights(context);
		context.getInput().lookAt(0.0F, -1.0F);
		for (int i = 0; i < 3; i++) {
			flights.tick(context, FAST_FLIGHT);
		}
		double[] out = new double[5];
		for (int i = 0; i < out.length; i++) {
			out[i] = distance(server);
			for (int j = 0; j < 10; j++) {
				flights.tick(context, FAST_FLIGHT);
			}
		}
		HearthAndHeritage.LOGGER.info("Grab moved out: {}", out);
		double half = HearthConfig.grab().pushSpeed / 2.0;
		for (int i = 1; i < out.length; i++) {
			check(Math.abs(out[i] - out[i - 1] - half) < 0.1, "went from " + out[i - 1] + " to " + out[i] + " in half a second");
		}
		context.waitTicks(60);
		double range = HearthConfig.grab().maxRange;
		check(Math.abs(distance(server) - range) < 0.01, "stopped at " + distance(server) + " instead of " + range);
		check(health(server, EntityType.IRON_GOLEM) < golem, "it did not hurt what was in its way");

		// Up in the air: everything it holds is around it, and nothing trails behind.
		look(context, 0.0F, -30.0F);
		context.waitTicks(30);
		check(held(server) == most, "holds " + held(server) + " instead of " + most + " far out");
		Vec3 high = center(server);
		int[] around = server.computeOnServer(s -> {
			int near = 0;
			int far = 0;
			for (BlockPos pos : BlockPos.betweenClosed(-40, -50, -20, 40, 10, 100)) {
				if (!s.overworld().getBlockState(pos).isAir()) {
					if (pos.distToCenterSqr(high) < 49.0) {
						near++;
					} else {
						far++;
					}
				}
			}
			return new int[]{near, far};
		});
		check(around[0] == most && around[1] == 0, around[0] + " blocks around the center and " + around[1] + " elsewhere in the air");
		context.takeScreenshot("grab_far_out");

		// Crouching brings it closer at a steady speed, even while looking at the ground.
		context.getInput().holdKey(options -> options.keyShift);
		look(context, 0.0F, 10.0F);
		context.waitTicks(10);
		double from = distance(server);
		context.waitTicks(20);
		check(Math.abs(from - distance(server) - HearthConfig.grab().pullSpeed) < 0.1, "came from " + from + " to " + distance(server) + " in a second");
		context.waitTicks(80);
		check(distance(server) > 7.0 && distance(server) < 9.0, "came as close as " + distance(server));
		context.takeScreenshot("grab_close");
		context.getInput().releaseKey(options -> options.keyShift);

		// Along the ground it keeps picking up blocks and loses the oldest.
		flights = new Flights(context);
		for (int i = 0; i <= 60; i++) {
			context.getInput().lookAt(-30.0F + i, 5.0F);
			flights.tick(context, FAST_FLIGHT);
		}
		check(held(server) == most, "holds " + held(server) + " instead of " + most + " after a sweep");
		double height = server.computeOnServer(s -> {
			int highest = -64;
			for (BlockPos pos : BlockPos.betweenClosed(-60, -61, -20, 60, 0, 100)) {
				if (pos.distToCenterSqr(GrabServer.center(player(s))) > 64.0 && !s.overworld().getBlockState(pos).isAir()) {
					highest = Math.max(highest, pos.getY());
				}
			}
			return (double) highest;
		});
		HearthAndHeritage.LOGGER.info("Dropped blocks reach up to {}", height);
		check(height < -50.0, "dropped blocks are stacked up to " + height);

		// The wheel changes the size instead of the slot, and with less room blocks fall off.
		context.getInput().scroll(-1);
		context.waitTicks(30);
		check(held(server) == HearthConfig.grab().maxBlocks(5.0), "holds " + held(server) + " with a smaller radius");
		context.getInput().scroll(1);
		context.waitTicks(3);
		context.takeScreenshot("grab_swept");
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(50);
		check(center(server) == null, "letting go did not end the grab");
		Count after = count(server);
		HearthAndHeritage.LOGGER.info("Grab blocks: {} then {}", before, after);
		check(after.blocks() == before.blocks(), "ground went from " + before.blocks() + " to " + after.blocks() + " blocks");
		check(after.bedrock() == before.bedrock(), "bedrock moved");
		int moved = 0;
		for (BlockPos pos : THINGS) {
			moved += server.computeOnServer(s -> s.overworld().getBlockState(pos) != things.get(pos)) ? 1 : 0;
		}
		check(moved > 0, "nothing of what stood there moved");
		checkSaved(server);
		checkSeen(context, server);
		look(context, -35.0F, 15.0F);
		context.waitTicks(20);
		context.takeScreenshot("grab_house_after");
		check(count(server).equals(after), "terrain kept moving after letting go");

		aim(context, server);
	}

	/** Where the ray comes from and what it goes through, with a bedrock wall to look at. */
	private static void aim(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("fill -30 -60 -50 30 -40 -50 bedrock");
		server.runCommand("tp @a 0.5 -60 -20.5 180 0");
		server.runCommand("fill -5 -60 -25 5 -60 -25 bedrock");
		server.runCommand("fill -5 -59 -25 5 -59 -25 smooth_stone_slab");
		server.runCommand("setblock 0 -59 -23 oak_trapdoor[open=true,facing=east]");
		server.runOnServer(s -> HearthConfig.grab().maxPullRadius = 2.0);
		context.waitTicks(20);
		look(context, 180.0F, 0.0F);
		hold(context);
		context.waitTicks(20);
		double eye = server.computeOnServer(s -> player(s).getEyeY());
		// The bedrock wall is the only thing in its way. What little it picked up rests against that.
		Vec3 seen = center(server);
		check(Math.abs(seen.x - 0.5) < 0.05 && Math.abs(seen.y - eye) < 0.05 && seen.z < -46.0, "through the gaps it went to " + seen);

		// Half a block lower the slab is in the way.
		context.runOnClient(client -> ClientPlayNetworking.send(new GrabCameraPayload(new Vec3(0.0, 1.3, 0.0))));
		context.waitTicks(10);
		check(center(server).z > -26.0, "a lower camera still sees over the slab, to " + center(server));
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(45);

		// A camera far from the player is not believed.
		hold(context);
		context.runOnClient(client -> ClientPlayNetworking.send(new GrabCameraPayload(new Vec3(0.0, 9.0, 0.0))));
		context.waitTicks(20);
		check(Math.abs(center(server).y - eye) < 2.0, "aims from " + center(server).y);
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(45);

		// A bigger player looks from higher up.
		server.runCommand("fill -5 -59 -30 5 -50 -15 air");
		server.runCommand("attribute @p minecraft:scale base set 3");
		context.waitTicks(40);
		look(context, 180.0F, 0.0F);
		hold(context);
		context.waitTicks(20);
		double tall = server.computeOnServer(s -> player(s).getEyeY());
		check(tall > eye + 3.0, "the player did not grow");
		Vec3 above = center(server);
		check(Math.abs(above.x - 0.5) < 0.05 && Math.abs(above.y - tall) < 0.05 && above.z < -46.0, "a tall player aims at " + above + " from " + tall);
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(45);
		server.runCommand("attribute @p minecraft:scale base set 1");
	}
}

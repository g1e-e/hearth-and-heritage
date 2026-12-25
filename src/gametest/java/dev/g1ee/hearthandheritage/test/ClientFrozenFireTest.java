package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.worldheart.TimeGrab;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything that burns or has a moving texture, one at a time: it moves while time goes on, and not in a cube. */
public final class ClientFrozenFireTest implements FabricClientGameTest {
	private static final Map<String, List<String>> SUBJECTS = new LinkedHashMap<>();

	static {
		SUBJECTS.put("fire", List.of("fill -1 -60 5 1 -59 5 netherrack", "fill -1 -58 5 1 -58 5 fire", "fill -1 -60 4 1 -60 4 netherrack", "fill -1 -59 4 1 -59 4 fire"));
		SUBJECTS.put("soul_fire", List.of("fill -1 -60 5 1 -59 5 soul_soil", "fill -1 -58 5 1 -58 5 soul_fire", "fill -1 -60 4 1 -60 4 soul_soil", "fill -1 -59 4 1 -59 4 soul_fire"));
		SUBJECTS.put("burning_mob", List.of("summon zombie 0.5 -59.5 4.5 {NoAI:1b,NoGravity:1b,Silent:1b,HasVisualFire:1b,Rotation:[180f,0f]}"));
		SUBJECTS.put("block_display", List.of("summon block_display 0 -59 4 {block_state:{Name:\"minecraft:magma_block\"}}"));
		SUBJECTS.put("falling_block", List.of("summon falling_block 0.5 -59 4.5 {BlockState:{Name:\"minecraft:magma_block\"},NoGravity:1b,Time:-30000}"));
		SUBJECTS.put("minecart", List.of("summon minecart 0.5 -59 4.5 {NoGravity:1b,DisplayState:{Name:\"minecraft:magma_block\"}}"));
		SUBJECTS.put("blaze", List.of("summon blaze 0.5 -59.5 4.5 {NoAI:1b,Silent:1b,HasVisualFire:1b}"));
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamemode creative @a");
			server.runCommand("gamerule spawn_mobs false");
			server.runCommand("gamerule fire_spread_radius_around_player 0");
			server.runCommand("gamerule advance_time false");
			server.runCommand("time set 6000");
			server.runCommand("tp @a 0.5 -60 0.5 0 0");
			world.getClientLevel().waitForChunksRender();
			ClientTimeGrabTest.giveWorldHeart(context, server);
			context.runOnClient(client -> client.options.hideGui = true);
			List<String> wrong = new ArrayList<>();
			SUBJECTS.forEach((name, commands) -> {
				commands.forEach(server::runCommand);
				context.waitTicks(15);
				int moving = changes(context, name + "_moving", 7);
				ClientTimeGrabTest.hold(server, new Vec3(0.5, -58.0, 5.0), 3.0);
				context.waitTicks(5);
				int frozen = changes(context, name + "_frozen", 7) + changes(context, name + "_later", 24);
				HearthAndHeritage.LOGGER.info("Structure {}: {} pixels change, {} in the cube", name, moving, frozen);
				if (moving == 0 || frozen > 0) {
					wrong.add(name + " (" + moving + " pixels change, " + frozen + " in the cube)");
				}
				server.runOnServer(s -> TimeGrab.cancel(s.getPlayerList().getPlayers().getFirst()));
				server.runCommand("kill @e[type=!player]");
				server.runCommand("fill -3 -60 2 3 -54 8 air");
				context.waitTicks(25);
			});
			if (!wrong.isEmpty()) {
				throw new AssertionError("not as it should be: " + wrong);
			}
			context.runOnClient(client -> client.options.hideGui = false);
		}
	}

	private static int changes(ClientGameTestContext context, String name, int ticks) {
		Path first = context.takeScreenshot(name + "_1");
		context.waitTicks(ticks);
		return ClientTimeGrabTest.differentPixels(first, context.takeScreenshot(name + "_2"));
	}
}

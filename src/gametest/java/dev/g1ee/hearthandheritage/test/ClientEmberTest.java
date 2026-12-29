package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.ember.ClientEmber;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritage;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritageHud;
import dev.g1ee.hearthandheritage.compat.Compat;
import dev.g1ee.hearthandheritage.ember.Ember;
import dev.g1ee.hearthandheritage.ember.EmberServer;
import dev.g1ee.hearthandheritage.ember.SoulEmber;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.lwjgl.glfw.GLFW;

import java.util.Objects;
import java.util.function.Function;

/** An Ember with real keys: the gauge, eating fuel, not eating what is being placed, the stream, and evolving. */
public final class ClientEmberTest implements FabricClientGameTest {
	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	private static <T> T server(TestSingleplayerContext world, Function<ServerPlayer, T> of) {
		return world.getServer().computeOnServer(s -> of.apply(s.getPlayerList().getPlayers().getFirst()));
	}

	private static void hold(ClientGameTestContext context, TestSingleplayerContext world, ItemStack stack) {
		world.getServer().runOnServer(s -> s.getPlayerList().getPlayers().getFirst().getInventory().setItem(0, stack));
		context.waitTicks(3);
	}

	private static void use(ClientGameTestContext context, int ticks) {
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
		context.waitTicks(ticks);
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
		context.waitTicks(3);
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			var commands = world.getServer();
			commands.runCommand("gamemode survival @a");
			commands.runCommand("time set 13500");
			commands.runCommand("tp @a 0.5 -60 0.5 0 0");
			world.getServer().runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				player.getInventory().clearContent();
				player.getInventory().setSelectedSlot(0);
			});
			// As g1ee_ does it: Kindling's owner types the command.
			world.getServer().runOnServer(s -> Kindling.addOwnerForTest(s.getPlayerList().getPlayers().getFirst().getUUID()));
			context.runOnClient(client -> client.player.connection.sendCommand("hearth_and_heritage heritage ember"));
			world.getClientLevel().waitForChunksRender();
			context.waitFor(client -> ClientHeritage.active() == Ember.HERITAGE);
			check(context.computeOnClient(client -> ClientEmber.fuelTicks()) == 0, "ignited without eating");
			context.waitTicks(20);
			context.takeScreenshot("ember_spark");

			// The small flame of the spark.
			context.getInput().holdKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
			context.waitTicks(15);
			check(context.computeOnClient(client -> Ember.breath(client.player)).equals(java.util.Optional.of(false)), "no small flame");
			context.takeScreenshot("ember_small_flame");
			context.getInput().releaseKey(Objects.requireNonNull(ClientAbilities.abilityKey()));

			hold(context, world, new ItemStack(Items.COAL, 5));
			context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
			context.waitTicks(20);
			check(context.computeOnClient(client -> client.player.isUsingItem()), "not eating coal");
			context.takeScreenshot("ember_eating_coal");
			context.waitTicks(18);
			context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
			context.waitTicks(5);
			check(server(world, p -> p.getInventory().getItem(0).getCount()) == 4, "did not eat one coal");
			int fuel = context.computeOnClient(client -> ClientEmber.fuelTicks());
			check(fuel > 1500 && fuel <= 1600, "the client shows " + fuel);

			// Planks are placed when looking at a block, and eaten when not.
			hold(context, world, new ItemStack(Items.OAK_PLANKS, 5));
			use(context, 38);
			check(server(world, p -> p.getInventory().getItem(0).getCount()) == 4, "did not eat one plank");
			commands.runCommand("tp @a 0.5 -60 0.5 0 60");
			context.waitTicks(5);
			context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
			context.waitTicks(2);
			commands.runCommand("tp @a 0.5 -60 0.5 0 -40"); // still holding, now looking at nothing
			context.waitTicks(10);
			check(!context.computeOnClient(client -> client.player.isUsingItem()), "started eating while placing");
			context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
			context.waitTicks(3);
			check(server(world, p -> p.getInventory().getItem(0).getCount()) == 3, "did not place one plank");
			hold(context, world, ItemStack.EMPTY);

			// The stream, on a furnace.
			commands.runCommand("fill -3 -60 1 3 -57 8 air");
			commands.runCommand("setblock 0 -59 5 furnace[facing=north]");
			commands.runCommand("setblock 0 -60 5 stone");
			commands.runCommand("tp @a 0.5 -60 0.5 0 2");
			context.waitTicks(5);
			context.getInput().holdKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
			context.waitTicks(20);
			context.takeScreenshot("ember_stream");
			check(server(world, p -> p.level().getBlockState(new BlockPos(0, -59, 5)).getValue(BlockStateProperties.LIT)), "the furnace is not lit");
			context.getInput().releaseKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
			context.waitTicks(5);
			check(context.computeOnClient(client -> Ember.breath(client.player)).isEmpty(), "still breathing");

			if (Compat.CREATE) {
				commands.runCommand("setblock 0 -59 5 create:blaze_burner[blaze=smouldering]");
				context.waitTicks(5);
				context.getInput().holdKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
				context.waitTicks(20);
				context.getInput().releaseKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
				int[] times = server(world, p -> new int[] {EmberServer.fuel(p), p.level().getBlockEntity(new BlockPos(0, -59, 5))
						.saveWithoutMetadata(p.registryAccess()).getIntOr("burnTimeRemaining", 0)});
				check(times[1] > 0 && Math.abs(times[0] - times[1]) < 60, "the blaze burner burns for " + times[1] + ", the Ember for " + times[0]);
				context.takeScreenshot("ember_blaze_burner");
				// Without a blaze in it, flint and steel puts a plain fire in.
				commands.runCommand("setblock 0 -59 5 air");
				commands.runCommand("setblock 0 -59 5 create:blaze_burner[blaze=none]");
				context.waitTicks(5);
				context.getInput().holdKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
				context.waitTicks(20);
				context.getInput().releaseKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
				String lit = server(world, p -> p.level().getBlockState(new BlockPos(0, -59, 5)).toString());
				check(lit.contains("lit_blaze_burner"), "the empty blaze burner became " + lit);
			}
			check(!server(world, p -> p.level().getBlockState(new BlockPos(0, -59, 4)).is(Blocks.FIRE)), "left a fire");

			// Evolving: the gauge fills up with blue, then everything is.
			commands.runCommand("fillbiome -16 -64 -16 16 -40 16 soul_sand_valley");
			commands.runCommand("setblock 0 -59 5 air");
			world.getServer().runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				EmberServer.setFuelForTest(player, 5000);
				SoulEmber.setProgressForTest(player, SoulEmber.EVOLVE_TICKS / 2);
			});
			context.waitTicks(105); // the client hears of it now and then
			check(!context.computeOnClient(client -> ClientEmber.isSoul()), "evolved too soon");
			context.takeScreenshot("ember_evolving");
			world.getServer().runOnServer(s -> SoulEmber.setProgressForTest(s.getPlayerList().getPlayers().getFirst(), SoulEmber.EVOLVE_TICKS - 5));
			context.waitFor(client -> ClientEmber.isSoul() && Ember.isSoul(client.player));
			context.waitTicks(3);
			context.takeScreenshot("ember_evolved");
			context.waitTicks(40);
			context.getInput().holdKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
			context.waitTicks(20);
			context.takeScreenshot("ember_soul_stream");
			context.getInput().releaseKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
			context.runOnClient(client -> ClientHeritageHud.setPanelOpen(true));
			context.setScreen(() -> new InventoryScreen(Objects.requireNonNull(Minecraft.getInstance().player)));
			context.waitTicks(3);
			context.takeScreenshot("ember_soul_panel");
			context.runOnClient(client -> ClientHeritageHud.setPanelOpen(false));
			context.setScreen(() -> null);
		}
	}
}

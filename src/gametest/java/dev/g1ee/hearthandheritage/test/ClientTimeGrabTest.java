package dev.g1ee.hearthandheritage.test;

import com.mojang.blaze3d.platform.NativeImage;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritageHud;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.client.timefreeze.ClientFreeze;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import dev.g1ee.hearthandheritage.worldheart.TimeGrab;
import dev.g1ee.hearthandheritage.worldheart.WorldHeart;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ARGB;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** The World Heart's grab on a real client, with the real mouse: grow, let go, scroll, swap. */
public final class ClientTimeGrabTest implements FabricClientGameTest {
	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	private static FreezeBox box(ClientGameTestContext context) {
		return context.computeOnClient(client -> TimeFreeze.boxes(client.level).get(client.player.getUUID()));
	}

	private static double distance(ClientGameTestContext context) {
		return context.computeOnClient(client -> TimeFreeze.boxes(client.level).distance(client.player.getUUID()));
	}

	static int differentPixels(Path first, Path second) {
		return differentPixels(first, second, 0);
	}

	/** Those in which red, green or blue differ by more than this. */
	static int differentPixels(Path first, Path second, int tolerance) {
		try (NativeImage one = NativeImage.read(Files.newInputStream(first)); NativeImage other = NativeImage.read(Files.newInputStream(second))) {
			int different = 0;
			// The middle of the picture, which is all inside the cube.
			for (int x = one.getWidth() * 3 / 10; x < one.getWidth() * 7 / 10; x++) {
				for (int y = one.getHeight() * 3 / 10; y < one.getHeight() * 7 / 10; y++) {
					int a = one.getPixel(x, y);
					int b = other.getPixel(x, y);
					if (Math.abs(ARGB.red(a) - ARGB.red(b)) > tolerance || Math.abs(ARGB.green(a) - ARGB.green(b)) > tolerance || Math.abs(ARGB.blue(a) - ARGB.blue(b)) > tolerance) {
						different++;
					}
				}
			}
			return different;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	static void giveWorldHeart(ClientGameTestContext context, TestServerContext server) {
		server.runOnServer(s -> {
			ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
			Kindling.addOwnerForTest(player.getUUID());
			HeritageServer.setHeritageForTest(player, Kindling.ID);
			player.getInventory().clearContent();
			Kindling.equipped(player).setItem(0, new ItemStack(WorldHeart.ITEM));
		});
		context.waitTicks(5);
		context.runOnClient(client -> ClientHeritageHud.setPanelOpen(false));
		context.getInput().pressKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
		context.waitFor(client -> ClientAbilities.awakening() != null);
	}

	/** A cube along the grid. */
	static void hold(TestServerContext server, Vec3 center, double half) {
		server.runOnServer(s -> hold(s, center, half));
	}

	static void hold(MinecraftServer server, Vec3 center, double half) {
		TimeGrab.holdForTest(server.getPlayerList().getPlayers().getFirst(), new FreezeBox(center, new Vec3(0, 0, 1), new Vec3(1, 0, 0), half));
	}

	static void swap(TestServerContext server, BlockPos by) {
		server.runOnServer(s -> TimeGrab.swapForTest(s.getPlayerList().getPlayers().getFirst(), by));
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamemode creative @a");
			server.runCommand("time set 6000");
			server.runCommand("tp @a 0.5 -60 0.5 0 0");
			// Things that move by themselves in every way there is.
			server.runCommand("fill -3 -60 6 3 -57 6 stone");
			server.runCommand("fill -2 -59 6 -1 -58 6 magma_block");
			server.runCommand("fill 1 -59 6 2 -58 6 sea_lantern");
			server.runCommand("fill -1 -58 4 1 -55 6 glass");
			server.runCommand("fill 0 -57 5 0 -55 5 air");
			server.runCommand("setblock 0 -55 5 water");
			server.runCommand("setblock -1 -60 5 campfire");
			server.runCommand("setblock 1 -60 5 enchanting_table");
			server.runCommand("setblock 1 -60 4 conduit[waterlogged=false]");
			server.runCommand("setblock -1 -60 4 spawner{SpawnData:{entity:{id:\"minecraft:pig\"}},Delay:200s}");
			server.runCommand("summon blaze 0 -59 4 {NoAI:1b,Silent:1b}");
			server.runCommand("summon item 0 -60 3.5 {Item:{id:\"minecraft:clock\"},Age:-32768s,PickupDelay:32767s}");
			world.getClientLevel().waitForChunksRender();
			giveWorldHeart(context, server);
			context.waitTicks(60);
			context.runOnClient(client -> client.options.hideGui = true);
			context.takeScreenshot("time_grab_before");

			context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
			context.waitTicks(12);
			FreezeBox growing = box(context);
			check(growing != null, "no cube while the mouse button is held");
			context.takeScreenshot("time_grab_growing");
			context.waitTicks(8);
			check(box(context).half() > growing.half(), "the cube does not grow");
			context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
			context.waitFor(client -> distance0(client) > 0);
			context.waitTicks(3);
			FreezeBox box = box(context);

			// Push the pale cube out of the way, then look at the frozen one twice.
			double near = distance(context);
			check(near < box.half() + 2, "the destination does not start on top of the cube");
			for (int i = 0; i < 40; i++) {
				context.getInput().scroll(1.0);
				context.waitTick();
			}
			// The pale cube takes a moment to come to rest, and it is in the picture.
			context.waitTicks(30);
			check(distance(context) > near + 40, "scrolling does not push the destination away, it is at " + distance(context));
			Path first = context.takeScreenshot("time_grab_frozen_1");
			context.waitTicks(37);
			Path second = context.takeScreenshot("time_grab_frozen_2");
			int different = differentPixels(first, second);
			check(different == 0, different + " pixels still move inside the cube");
			for (int i = 0; i < 45; i++) {
				context.getInput().scroll(-1.0);
				context.waitTick();
			}
			context.waitTicks(3);

			server.runCommand("tp @a 0.5 -60 0.5 -40 -20");
			context.waitTicks(5);
			check(box.equals(box(context)), "the first cube still follows the player");
			// It glides along with the camera, but stands where everything will land once that holds still.
			context.waitTicks(30);
			Vec3 off = context.computeOnClient(client -> ClientFreeze.shown().getFirst().destination().center()).subtract(box.center());
			check(off.distanceTo(new Vec3(Math.round(off.x), Math.round(off.y), Math.round(off.z))) < 0.02, "the destination is not on whole blocks but " + off + " away");
			context.takeScreenshot("time_grab_aiming");
			context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.waitFor(client -> TimeFreeze.boxes(client.level).isEmpty());
			context.waitTicks(10);
			context.takeScreenshot("time_grab_swapped");
			BlockPos conduit = new BlockPos(1, -60, 4);
			check(context.computeOnClient(client -> !client.level.getBlockState(conduit).is(Blocks.CONDUIT)), "nothing moved");
			boolean found = context.computeOnClient(client -> BlockPos.betweenClosedStream(conduit.offset(-10, -5, -10), conduit.offset(20, 20, 20))
					.anyMatch(pos -> client.level.getBlockState(pos).is(Blocks.CONDUIT)));
			check(found, "the conduit is gone");
			context.runOnClient(client -> client.options.hideGui = false);
		}
	}

	private static double distance0(Minecraft client) {
		return TimeFreeze.boxes(client.level).distance(client.player.getUUID());
	}
}

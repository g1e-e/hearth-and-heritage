package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritageHud;
import dev.g1ee.hearthandheritage.client.kindling.ClientKindling;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.kindling.KindlingServer;
import dev.g1ee.hearthandheritage.worldheart.WorldHeart;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.blockentity.state.BeaconRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/** The black beam, the ritual and the World Heart itself on a real client. */
public final class ClientWorldHeartTest implements FabricClientGameTest {
	private static final BlockPos BEACON = new BlockPos(0, -58, 12);

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	/** A larger picture; only for views without the GUI, which does not grow with it. */
	private static void shot(ClientGameTestContext context, String name) {
		context.takeScreenshot(TestScreenshotOptions.of(name).withSize(1280, 720));
	}

	private static List<Integer> beamColors(ClientGameTestContext context) {
		return context.computeOnClient(client -> {
			if (!(client.level.getBlockEntity(BEACON) instanceof BeaconBlockEntity beacon)) {
				return List.of();
			}
			BeaconRenderState state = new BeaconRenderState();
			state.blockPos = BEACON;
			BeaconRenderer.extract(beacon, state, 0.0F, Vec3.ZERO);
			return state.sections.stream().map(BeaconRenderState.Section::color).toList();
		});
	}

	/** Holds the use key with bread in hand until one is eaten, or for longer than eating takes. */
	private static boolean eatsBread(ClientGameTestContext context, TestSingleplayerContext world) {
		world.getServer().runOnServer(s -> s.getPlayerList().getPlayers().getFirst().getInventory().setItem(0, new ItemStack(Items.BREAD, 5)));
		context.waitTicks(3);
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
		context.waitTicks(10);
		boolean started = context.computeOnClient(client -> client.player.isUsingItem());
		if (started) {
			context.takeScreenshot("world_heart_eating_while_full");
		}
		context.waitTicks(30);
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
		context.waitTicks(3);
		int left = world.getServer().computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getInventory().getItem(0).getCount());
		world.getServer().runOnServer(s -> s.getPlayerList().getPlayers().getFirst().getInventory().clearContent());
		context.waitTicks(3);
		return started && left == 4;
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			var server = world.getServer();
			server.runCommand("gamemode creative @a");
			server.runCommand("time set 6000");
			server.runCommand("tp @a 0.5 -60 0.5 0 -15");
			server.runCommand("fill -2 -60 10 2 -60 14 iron_block");
			server.runCommand("fill -1 -59 11 1 -59 13 iron_block");
			server.runCommand("setblock 0 -58 12 beacon");
			server.runCommand("setblock 0 -55 12 red_stained_glass");
			world.getClientLevel().waitForChunksRender();
			context.waitFor(client -> client.level.getBlockEntity(BEACON) instanceof BeaconBlockEntity beacon && !beacon.getBeamSections().isEmpty(), 400);
			check(!beamColors(context).contains(0xFF000000), "the beam is black without an egg");
			context.runOnClient(client -> client.options.hideGui = true);
			shot(context, "world_heart_beam_before");

			server.runCommand("setblock 0 -57 12 dragon_egg");
			context.waitTicks(20);
			List<Integer> colors = beamColors(context);
			check(!colors.isEmpty() && colors.stream().allMatch(color -> color == 0xFF000000), "the beam is not black: " + colors);
			server.runCommand("setblock 0 -55 12 air");
			context.waitTicks(20);
			shot(context, "world_heart_beam_black");
			server.runCommand("time set 12800");
			context.waitTicks(20);
			shot(context, "world_heart_beam_black_dusk");
			server.runCommand("time set 6000");

			server.runCommand("summon lightning_bolt 3 -60 12");
			context.waitTicks(4);
			shot(context, "world_heart_ritual");
			context.waitTicks(60);
			check(beamColors(context).stream().noneMatch(color -> color == 0xFF000000), "the beam stayed black after the ritual");
			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				var hearts = s.overworld().getEntities(EntityType.ITEM, entity -> entity.getItem().is(WorldHeart.ITEM));
				check(hearts.size() == 1, "the ritual made " + hearts.size() + " World Hearts");
				// Beside it, just out of pickup range, looking at it.
				Vec3 at = hearts.getFirst().position();
				player.teleportTo(s.overworld(), at.x, at.y, at.z - 2.2, Set.of(), 0.0F, 32.0F, true);
			});
			context.waitTicks(10);
			shot(context, "world_heart_created");

			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				player.setGameMode(GameType.SURVIVAL);
				Kindling.addOwnerForTest(player.getUUID());
				HeritageServer.setHeritageForTest(player, Kindling.ID);
				player.getInventory().clearContent();
				player.getInventory().setItem(0, new ItemStack(WorldHeart.ITEM));
				player.getInventory().setSelectedSlot(0);
			});
			server.runCommand("tp @a 0.5 -60 0.5 180 0");
			context.waitTicks(20);
			context.runOnClient(client -> client.options.hideGui = false);
			context.waitTicks(20);
			context.takeScreenshot("world_heart_in_hand");

			// Equipped and awakened: a short click selects nothing. What holding does is in ClientTimeGrabTest.
			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				player.getInventory().clearContent();
				Kindling.equipped(player).setItem(0, new ItemStack(WorldHeart.ITEM));
			});
			context.waitTicks(5);
			context.runOnClient(client -> ClientHeritageHud.setPanelOpen(false));
			context.setScreen(() -> new InventoryScreen(Objects.requireNonNull(Minecraft.getInstance().player)));
			context.waitTicks(5);
			context.takeScreenshot("world_heart_equipped");
			context.setScreen(() -> null);
			check(!eatsBread(context, world), "ate while full without awakening");
			context.getInput().pressKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
			context.waitFor(client -> ClientAbilities.awakening() != null);
			context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
			context.waitTicks(5);
			check(context.computeOnClient(client -> ClientAbilities.awakening() != null), "clicking ended the awakening");
			context.takeScreenshot("world_heart_awakened");

			// The grab has the use key, also with food in hand. A short click lets go of the cube again.
			check(!eatsBread(context, world), "ate instead of grabbing");
			context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
			context.waitTicks(5);

			// Never hungry: once attuned, eating works while full.
			context.getInput().pressKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
			context.waitFor(client -> ClientAbilities.awakening() == null);
			server.runOnServer(s -> KindlingServer.addProgressForTest(s.getPlayerList().getPlayers().getFirst(), WorldHeart.ARTIFACT,
					KindlingServer.requiredTicks(WorldHeart.ARTIFACT)));
			context.waitFor(client -> ClientKindling.isHearth());
			check(eatsBread(context, world), "could not eat while full and attuned");
		}
	}
}

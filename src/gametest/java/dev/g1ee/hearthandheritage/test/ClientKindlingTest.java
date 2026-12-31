package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanel;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritageHud;
import dev.g1ee.hearthandheritage.client.kindling.ClientKindling;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.kindling.ArtifactSlot;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.kindling.KindlingServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Objects;

/** Kindling on a real client: equipping by mouse, both hotbars, evolving, and the revert button. */
public final class ClientKindlingTest implements FabricClientGameTest {
	private static ServerPlayer player(MinecraftServer server) {
		return server.getPlayerList().getPlayers().getFirst();
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	private static void openInventory(ClientGameTestContext context) {
		context.setScreen(() -> new InventoryScreen(Objects.requireNonNull(Minecraft.getInstance().player)));
		context.waitForScreen(InventoryScreen.class);
		context.waitTicks(3);
	}

	/** Moves the mouse to a menu slot of the open inventory and clicks it. */
	private static void clickSlot(ClientGameTestContext context, int index) {
		double[] at = context.computeOnClient(client -> {
			// The panel is right of the inventory, so its position gives the inventory's.
			HeritagePanel panel = Objects.requireNonNull(((HeritagePanelHost) client.screen).hearthAndHeritage$getPanel());
			int left = panel.getX() - HeritagePanel.GAP - 176;
			var slot = client.player.inventoryMenu.getSlot(index);
			double scale = client.getWindow().getGuiScale();
			return new double[]{(left + slot.x + 8) * scale, (panel.getY() + slot.y + 8) * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTick();
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
	}

	/** Clicks one of the panel's own buttons, counted from the top. */
	private static void clickPanelButton(ClientGameTestContext context, int button) {
		double[] at = context.computeOnClient(client -> {
			HeritagePanel panel = Objects.requireNonNull(((HeritagePanelHost) client.screen).hearthAndHeritage$getPanel());
			double scale = client.getWindow().getGuiScale();
			return new double[]{(panel.getX() + HeritagePanel.WIDTH / 2.0) * scale, (panel.getY() + 78 + button * 22) * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTick();
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
	}

	private static void expectSelected(ClientGameTestContext context, int slot, String after) {
		context.waitTicks(3);
		int selected = context.computeOnClient(client -> ClientAbilities.selectedSlot());
		check(selected == slot, after + " selected slot " + selected + " instead of " + slot);
	}

	private static int artifactSlot(ClientGameTestContext context, int slot) {
		return context.computeOnClient(client -> ArtifactSlot.firstIndex(client.player.inventoryMenu)) + slot;
	}

	/** Dying makes a new client player too: the artifact is gone, and equipping it again works like before. */
	private static void dieAndEquipAgain(ClientGameTestContext context, TestSingleplayerContext world) {
		world.getServer().runOnServer(server -> player(server).kill(player(server).level()));
		context.waitForScreen(DeathScreen.class);
		context.runOnClient(client -> client.player.respawn());
		context.waitFor(client -> client.screen == null && client.player != null && client.player.isAlive());
		context.waitTicks(10);
		check(context.computeOnClient(client -> Kindling.equipped(client.player).isEmpty()
				&& client.player.inventoryMenu.getSlot(ArtifactSlot.firstIndex(client.player.inventoryMenu)).getItem().isEmpty()), "the client still shows the dropped artifact");
		world.getServer().runOnServer(server -> {
			ServerPlayer player = player(server);
			player.level().getEntities(EntityTypeTest.forClass(ItemEntity.class), item -> true).forEach(ItemEntity::discard);
			player.getInventory().clearContent();
			player.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));
			player.getInventory().setItem(1, new ItemStack(Items.ECHO_SHARD));
			player.getInventory().setItem(2, new ItemStack(Items.HEART_OF_THE_SEA));
			player.getInventory().setItem(3, new ItemStack(Items.NETHER_STAR));
			TestContent.log(player).clear();
		});
		context.waitTicks(5);
		openInventory(context);
		clickSlot(context, InventoryMenu.USE_ROW_SLOT_START + 1);
		clickSlot(context, artifactSlot(context, 0));
		context.takeScreenshot("kindling_equipped_after_death");
		context.setScreen(() -> null);
		check(world.getServer().computeOnServer(server -> Kindling.equipped(player(server)).getItem(0).is(Items.ECHO_SHARD)), "after dying, equipping did not reach the server");
		check(context.computeOnClient(client -> Kindling.equipped(client.player).getItem(0).is(Items.ECHO_SHARD)), "after dying, equipping was not seen by the side hotbar");
		context.getInput().pressKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
		context.waitFor(client -> ClientAbilities.awakening() != null);
		context.takeScreenshot("kindling_awakened_after_death");
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
		check(world.getServer().computeOnServer(server -> TestContent.log(player(server)).contains("shard")), "after dying, a click did not reach the artifact");
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getClientLevel().waitForChunksRender();
			world.getServer().runOnServer(server -> {
				ServerPlayer player = player(server);
				player.setGameMode(GameType.SURVIVAL);
				Kindling.addOwnerForTest(player.getUUID());
				HeritageServer.setHeritageForTest(player, Kindling.ID);
				player.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));
				player.getInventory().setItem(1, new ItemStack(Items.ECHO_SHARD));
				player.getInventory().setItem(2, new ItemStack(Items.HEART_OF_THE_SEA));
				player.getInventory().setItem(3, new ItemStack(Items.NETHER_STAR));
			});
			context.waitTicks(5);

			// Equip with the mouse. The test world's player is not the real owner, but is an allowed test owner.
			context.runOnClient(client -> ClientHeritageHud.setPanelOpen(true));
			openInventory(context);
			context.takeScreenshot("kindling_panel_empty");
			clickSlot(context, InventoryMenu.USE_ROW_SLOT_START + 1);
			clickSlot(context, artifactSlot(context, 0));
			check(world.getServer().computeOnServer(server -> Kindling.equipped(player(server)).getItem(0).is(Items.ECHO_SHARD)), "clicking did not equip on the server");
			world.getServer().runOnServer(server -> KindlingServer.addProgressForTest(player(server), TestContent.shard,
					(int) (KindlingServer.requiredTicks(TestContent.shard) * 0.375)));
			context.waitTicks(5);
			context.takeScreenshot("kindling_panel_equipped");
			context.runOnClient(client -> ClientHeritageHud.setPanelOpen(false));
			openInventory(context);
			context.takeScreenshot("kindling_inventory");
			context.runOnClient(client -> ClientHeritageHud.setPanelOpen(true));
			context.setScreen(() -> null);

			// Awakened as a Kindling: one slot, and the sword stays in the hand.
			context.getInput().pressKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
			context.waitFor(client -> ClientAbilities.awakening() != null);
			check(context.computeOnClient(client -> client.player.getMainHandItem().is(Items.IRON_SWORD)), "the hand changed when awakening");
			context.takeScreenshot("kindling_awakened");
			context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.waitTicks(3);
			check(world.getServer().computeOnServer(server -> TestContent.log(player(server)).contains("shard")), "a click did not reach the artifact");

			dieAndEquipAgain(context, world);

			// Evolve while awakened.
			world.getServer().runOnServer(server -> KindlingServer.addProgressForTest(player(server), TestContent.shard, KindlingServer.requiredTicks(TestContent.shard)));
			context.waitFor(client -> ClientKindling.isHearth());
			openInventory(context);
			clickSlot(context, InventoryMenu.USE_ROW_SLOT_START + 2);
			clickSlot(context, artifactSlot(context, 0));
			clickSlot(context, InventoryMenu.USE_ROW_SLOT_START + 3);
			clickSlot(context, artifactSlot(context, 2));
			clickSlot(context, artifactSlot(context, 2)); // picks it up
			check(world.getServer().computeOnServer(server -> player(server).inventoryMenu.getCarried().is(Items.NETHER_STAR)), "could not pick up from an artifact slot");
			clickSlot(context, artifactSlot(context, 2));
			context.getInput().setCursorPos(1, 1);
			context.waitTicks(3);
			check(world.getServer().computeOnServer(server -> Kindling.equipped(player(server)).getItem(2).is(Items.NETHER_STAR)), "could not equip a third slot as The Hearth");
			context.takeScreenshot("hearth_panel");
			context.setScreen(() -> null);
			context.waitTicks(2);
			context.takeScreenshot("hearth_awakened_attuned");
			context.getInput().scroll(-1);
			expectSelected(context, 2, "scrolling away from the attuned slot");
			context.getInput().scroll(1);
			expectSelected(context, 1, "scrolling back");
			check(world.getServer().computeOnServer(server -> AbilityServer.selectedSlot(player(server))) == 1, "scrolling did not reach the server");
			check(context.computeOnClient(client -> client.player.getMainHandItem().is(Items.IRON_SWORD)), "selecting an artifact changed the hand");
			context.takeScreenshot("hearth_awakened_equipped");

			// Number keys 1 to 3 pick the equipped slots, scrolling wraps among them, and the offhand key toggles the attuned one.
			context.getInput().pressKey(options -> options.keyHotbarSlots[2]);
			expectSelected(context, 3, "key 3");
			context.getInput().pressKey(options -> options.keySwapOffhand);
			expectSelected(context, Kindling.ATTUNED_SLOT, "the offhand key");
			context.getInput().pressKey(options -> options.keySwapOffhand);
			expectSelected(context, 3, "the offhand key again");
			context.getInput().scroll(-1);
			expectSelected(context, 1, "scrolling past the last slot");
			context.getInput().pressKey(options -> options.keySwapOffhand);
			context.getInput().pressKey(options -> options.keyHotbarSlots[0]);
			expectSelected(context, 1, "key 1 from the attuned slot");
			check(world.getServer().computeOnServer(server -> AbilityServer.selectedSlot(player(server))) == 1, "the keys did not reach the server");
			check(context.computeOnClient(client -> client.player.getMainHandItem().is(Items.IRON_SWORD) && client.player.getOffhandItem().isEmpty()),
					"a select key also moved something in the hands");

			// Another dimension makes a new client player: the slots must come back filled.
			world.getServer().runOnServer(server -> player(server).teleportTo(server.getLevel(Level.NETHER), 0.5, 100.0, 0.5, java.util.Set.of(), 0.0F, 0.0F, true));
			context.waitFor(client -> client.level != null && client.level.dimension() == Level.NETHER && client.player != null, 1200);
			context.waitTicks(10);
			check(context.computeOnClient(client -> Kindling.equipped(client.player).getItem(2).is(Items.NETHER_STAR) && Kindling.isHearth(client.player)),
					"changing dimension emptied the slots on the client");
			openInventory(context);
			clickSlot(context, artifactSlot(context, 2));
			check(context.computeOnClient(client -> Kindling.equipped(client.player).getItem(2).isEmpty()), "after changing dimension, unequipping was not seen by the side hotbar");
			clickSlot(context, artifactSlot(context, 2));
			check(context.computeOnClient(client -> Kindling.equipped(client.player).getItem(2).is(Items.NETHER_STAR)), "after changing dimension, equipping was not seen by the side hotbar");
			context.setScreen(() -> null);

			// The creative inventory must not show or break on the extra slots.
			world.getServer().runOnServer(server -> player(server).setGameMode(GameType.CREATIVE));
			context.waitTicks(5);
			context.setScreen(() -> new CreativeModeInventoryScreen(Minecraft.getInstance().player, Minecraft.getInstance().player.connection.enabledFeatures(), false));
			context.waitTicks(3);
			context.getInput().setCursorPos(596, 399); // the inventory tab, at the test window's 854x480
			context.waitTick();
			context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.waitTicks(3);
			context.takeScreenshot("hearth_creative");
			context.setScreen(() -> null);
			world.getServer().runOnServer(server -> player(server).setGameMode(GameType.SURVIVAL));
			context.waitTicks(5);

			// Revert asks first.
			openInventory(context);
			clickPanelButton(context, 0);
			check(context.computeOnClient(client -> ClientKindling.isConfirmingRevert()), "the revert button did nothing");
			check(context.computeOnClient(client -> ClientKindling.isHearth()), "reverted without asking");
			context.takeScreenshot("hearth_revert_confirm");
			clickPanelButton(context, 0); // cancel
			check(context.computeOnClient(client -> ClientKindling.isHearth() && !ClientKindling.isConfirmingRevert()), "cancel did not cancel");
			clickPanelButton(context, 0);
			clickPanelButton(context, 1);
			context.waitFor(client -> !ClientKindling.isHearth());
			context.waitTicks(3);
			context.takeScreenshot("hearth_reverted");
			List<ItemStack> equipped = world.getServer().computeOnServer(server -> List.copyOf(Kindling.equipped(player(server)).getItems()));
			check(equipped.get(0).is(Items.HEART_OF_THE_SEA) && equipped.get(2).isEmpty(), "wrong artifacts after reverting: " + equipped);
			context.setScreen(() -> null);
		}
	}
}

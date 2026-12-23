package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritageHud;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Objects;

/**
 * End to end on a real client: the ability key awakens, the awakening hotbar draws, scrolling moves
 * the selection, a bound click reaches the skill on the server, and the inventory opens with the
 * heritage panel. Screenshots land in the run directory's screenshots folder.
 */
public final class ClientSmokeTest implements FabricClientGameTest {
	private static ServerPlayer player(MinecraftServer server) {
		return server.getPlayerList().getPlayers().getFirst();
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getClientLevel().waitForChunksRender();
			world.getServer().runOnServer(server -> HeritageServer.setHeritageForTest(player(server), TestContent.awakeningHeritage.id()));
			context.waitTicks(5);

			context.getInput().pressKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
			context.waitFor(client -> ClientAbilities.awakening() != null);
			check(world.getServer().computeOnServer(server -> AbilityServer.awakening(player(server)) != null), "server is not awakened");
			context.takeScreenshot("hearth_and_heritage_awakened");

			context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.waitTicks(5);
			List<String> log = world.getServer().computeOnServer(server -> List.copyOf(TestContent.log(player(server))));
			check(log.contains("strike"), "a bound left click did not reach the skill: " + log);

			context.getInput().scroll(-1);
			context.waitFor(client -> ClientAbilities.selectedSlot() == 1);
			context.waitTicks(2);
			check(world.getServer().computeOnServer(server -> AbilityServer.selectedSlot(player(server))) == 1, "scrolling did not select slot 1 on the server");
			context.takeScreenshot("hearth_and_heritage_slot_1");

			context.runOnClient(client -> ClientHeritageHud.setPanelOpen(false));
			context.setScreen(() -> new InventoryScreen(Objects.requireNonNull(Minecraft.getInstance().player)));
			context.waitForScreen(InventoryScreen.class);
			context.waitTicks(2);
			context.takeScreenshot("hearth_and_heritage_inventory_closed");
			context.clickScreenButton(">");
			context.waitTicks(2);
			check(context.computeOnClient(client -> ClientHeritageHud.isPanelOpen()), "the > tab did not open the panel");
			context.takeScreenshot("hearth_and_heritage_inventory_open");
			context.clickScreenButton("<");
			context.waitTicks(2);
			check(!context.computeOnClient(client -> ClientHeritageHud.isPanelOpen()), "the < tab did not close the panel");
			context.setScreen(() -> null);

			context.getInput().pressKey(Objects.requireNonNull(ClientAbilities.abilityKey()));
			context.waitFor(client -> ClientAbilities.awakening() == null);
		}
	}
}

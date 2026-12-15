package dev.g1ee.hearthandheritage.client.artifice;

import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeSlot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * The in-game vertical Artifice hotbar, flush with the right edge. Stays visible while the
 * survival inventory is open: inventory Artifice slots now live in a separate panel, so the two
 * no longer overlap.
 */
final class ArtificeHud {
	private ArtificeHud() {
	}

	static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		if (player == null || !ClientArtifice.isActive() || minecraft.options.hideGui || player.isSpectator()) {
			return;
		}
		int x0 = ArtificeHotbar.barX(graphics.guiWidth());
		int y0 = ArtificeHotbar.barY(minecraft, player, graphics.guiHeight());
		ArtificeHotbar.drawBar(graphics, x0, y0, ClientArtifice.selectedSlot());

		for (int i = 0; i < ArtificeSlot.COUNT; i++) {
			ItemStack stack = ClientArtifice.displayStack(i);
			if (!stack.isEmpty()) {
				int x = ArtificeHotbar.itemX(graphics.guiWidth());
				int y = ArtificeHotbar.itemY(y0, i);
				graphics.item(player, stack, x, y, 100 + i);
				graphics.itemDecorations(minecraft.font, stack, x, y);
			}
		}
	}
}

package dev.g1ee.hearthandheritage.client.gui;

import dev.g1ee.hearthandheritage.client.mixin.SlotAccessor;
import dev.g1ee.hearthandheritage.kindling.ArtifactSlot;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;

import java.util.List;

/**
 * Where the artifact slots are in the inventory window: right of the player, stacked up from just
 * above the offhand slot, first slot on top. The inventory screen draws and handles their items.
 */
public final class ArtifactSlots {
	private static final Identifier SLOT_SPRITE = Identifier.withDefaultNamespace("container/slot");
	private static final int SLOT = 18;

	private ArtifactSlots() {
	}

	private static List<ArtifactSlot> unlocked(InventoryMenu menu) {
		return menu.slots.stream().filter(ArtifactSlot.class::isInstance).map(ArtifactSlot.class::cast).filter(ArtifactSlot::isUnlocked).toList();
	}

	/** Places the slots; needed again whenever the number of them changes. */
	public static void layout(InventoryMenu menu) {
		Slot offhand = menu.getSlot(InventoryMenu.SHIELD_SLOT);
		List<ArtifactSlot> slots = unlocked(menu);
		for (int i = 0; i < slots.size(); i++) {
			SlotAccessor position = (SlotAccessor) (Slot) slots.get(i);
			position.hearthAndHeritage$setX(offhand.x);
			position.hearthAndHeritage$setY(offhand.y - (slots.size() - i) * SLOT);
		}
	}

	/** The slots' wells, which vanilla's inventory texture does not have. */
	public static void drawWells(GuiGraphicsExtractor graphics, InventoryMenu menu, int leftPos, int topPos) {
		for (ArtifactSlot slot : unlocked(menu)) {
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_SPRITE, leftPos + slot.x - 1, topPos + slot.y - 1, SLOT, SLOT);
		}
	}
}

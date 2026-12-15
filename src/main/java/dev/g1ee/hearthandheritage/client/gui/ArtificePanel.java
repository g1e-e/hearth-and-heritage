package dev.g1ee.hearthandheritage.client.gui;

import dev.g1ee.hearthandheritage.client.mixin.SlotAccessor;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeSlot;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;

/**
 * A tight recipe-book-styled frame around the Artifice inventory slots in a vertical column.
 * It sits to the right of the Heritage panel when that panel is open, or to the right of the
 * inventory when it is closed, and is shown only when the local player owns Artifice.
 */
public class ArtificePanel {
	/** The recipe-book panel's 8px bezel; the slot column sits flush against its inner edge. */
	public static final int BORDER = 8;
	public static final int SLOT_SIZE = 18;
	public static final int SLOT_X = BORDER;
	public static final int SLOT_Y = BORDER;
	public static final int WIDTH = BORDER + SLOT_SIZE + BORDER;
	public static final int HEIGHT = BORDER + ArtificeSlot.COUNT * SLOT_SIZE + BORDER;

	private static final Identifier RECIPE_BOOK_LOCATION = Identifier.withDefaultNamespace("textures/gui/recipe_book.png");
	private static final Identifier SLOT_SPRITE = Identifier.withDefaultNamespace("container/slot");
	private static final int PANEL_U = 1;
	private static final int PANEL_V = 1;
	private static final int PANEL_SRC_W = 147;
	private static final int PANEL_SRC_H = 166;
	private static final int TEX_SIZE = 256;

	private int x;
	private int y;
	private boolean visible;
	private boolean overlay;

	public ArtificePanel() {
	}

	public void setPosition(int x, int y) {
		this.x = x;
		this.y = y;
	}

	public int getX() {
		return x;
	}

	public int getY() {
		return y;
	}

	public boolean isVisible() {
		return visible;
	}

	public void setVisible(boolean visible) {
		this.visible = visible;
	}

	/** True when the panel is clamped over the inventory (or the Heritage panel) because the screen is too narrow. */
	public boolean isOverlay() {
		return overlay;
	}

	public void setOverlay(boolean overlay) {
		this.overlay = overlay;
	}

	/** True anywhere over the visible panel, including its slots. */
	public boolean containsPoint(double mouseX, double mouseY) {
		return visible && mouseX >= x && mouseX < x + WIDTH && mouseY >= y && mouseY < y + HEIGHT;
	}

	/** Place the Artifice menu slots over this panel's slot column (slot 0 on top). */
	public void layoutSlots(AbstractContainerMenu menu, int leftPos, int topPos) {
		int slotX = this.x + SLOT_X + 1 - leftPos;
		int slotY0 = this.y + SLOT_Y + 1 - topPos;
		for (Slot slot : menu.slots) {
			if (slot instanceof ArtificeSlot artifice) {
				SlotAccessor access = (SlotAccessor) slot;
				access.hearthAndHeritage$setX(slotX);
				access.hearthAndHeritage$setY(slotY0 + artifice.artificeIndex() * SLOT_SIZE);
			}
		}
	}

	/** Background and slot frames. Drawn in the inventory's background pass so menu items render on top. */
	public void extractBackgroundLayer(GuiGraphicsExtractor graphics) {
		if (!visible) {
			return;
		}
		blitPanel(graphics, x, y, WIDTH, HEIGHT);
		for (int i = 0; i < ArtificeSlot.COUNT; i++) {
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_SPRITE, x + SLOT_X, y + SLOT_Y + i * SLOT_SIZE, SLOT_SIZE, SLOT_SIZE);
		}
	}

	/** Nine-slice the vanilla recipe-book panel so a smaller bar keeps the same border treatment. */
	private static void blitPanel(GuiGraphicsExtractor graphics, int x, int y, int w, int h) {
		var pipeline = RenderPipelines.GUI_TEXTURED;
		int u = PANEL_U;
		int v = PANEL_V;
		int srcW = PANEL_SRC_W;
		int srcH = PANEL_SRC_H;
		int b = BORDER;
		// corners
		graphics.blit(pipeline, RECIPE_BOOK_LOCATION, x, y, u, v, b, b, TEX_SIZE, TEX_SIZE);
		graphics.blit(pipeline, RECIPE_BOOK_LOCATION, x + w - b, y, u + srcW - b, v, b, b, TEX_SIZE, TEX_SIZE);
		graphics.blit(pipeline, RECIPE_BOOK_LOCATION, x, y + h - b, u, v + srcH - b, b, b, TEX_SIZE, TEX_SIZE);
		graphics.blit(pipeline, RECIPE_BOOK_LOCATION, x + w - b, y + h - b, u + srcW - b, v + srcH - b, b, b, TEX_SIZE, TEX_SIZE);
		// edges
		graphics.blit(pipeline, RECIPE_BOOK_LOCATION, x + b, y, u + b, v, w - 2 * b, b, srcW - 2 * b, b, TEX_SIZE, TEX_SIZE);
		graphics.blit(pipeline, RECIPE_BOOK_LOCATION, x + b, y + h - b, u + b, v + srcH - b, w - 2 * b, b, srcW - 2 * b, b, TEX_SIZE, TEX_SIZE);
		graphics.blit(pipeline, RECIPE_BOOK_LOCATION, x, y + b, u, v + b, b, h - 2 * b, b, srcH - 2 * b, TEX_SIZE, TEX_SIZE);
		graphics.blit(pipeline, RECIPE_BOOK_LOCATION, x + w - b, y + b, u + srcW - b, v + b, b, h - 2 * b, b, srcH - 2 * b, TEX_SIZE, TEX_SIZE);
		// interior
		graphics.blit(pipeline, RECIPE_BOOK_LOCATION, x + b, y + b, u + b, v + b, w - 2 * b, h - 2 * b, srcW - 2 * b, srcH - 2 * b, TEX_SIZE, TEX_SIZE);
	}
}

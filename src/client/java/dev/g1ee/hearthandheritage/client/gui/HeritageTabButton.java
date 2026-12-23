package dev.g1ee.hearthandheritage.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/**
 * The small tab that opens and closes the heritage panel. It is drawn in the inventory window's own
 * style (light grey face, black outline with cut corners, white top-left highlight, grey bottom-right
 * shade, dark grey label) so it reads as part of the inventory rather than as a separate button.
 */
public class HeritageTabButton extends Button {
	private static final int OUTLINE = 0xFF000000;
	private static final int FACE = 0xFFC6C6C6;
	private static final int FACE_HOVERED = 0xFFDADADA;
	private static final int HIGHLIGHT = 0xFFFFFFFF;
	private static final int SHADE = 0xFF555555;
	private static final int LABEL_COLOR = 0xFF404040;

	public HeritageTabButton(Component message, OnPress onPress) {
		super(0, 0, HeritagePanel.TAB_WIDTH, HeritagePanel.TAB_HEIGHT, message, onPress, DEFAULT_NARRATION);
		setTooltip(Tooltip.create(HeritagePanel.LABEL));
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		int x = getX();
		int y = getY();
		int x2 = x + getWidth();
		int y2 = y + getHeight();
		// Outline with the corner pixels left out, like the inventory window's rounded corners.
		graphics.fill(x + 1, y, x2 - 1, y + 1, OUTLINE);
		graphics.fill(x + 1, y2 - 1, x2 - 1, y2, OUTLINE);
		graphics.fill(x, y + 1, x + 1, y2 - 1, OUTLINE);
		graphics.fill(x2 - 1, y + 1, x2, y2 - 1, OUTLINE);
		graphics.fill(x + 1, y + 1, x2 - 1, y2 - 1, isHoveredOrFocused() ? FACE_HOVERED : FACE);
		// Bevel: white along the top and left, grey along the bottom and right.
		graphics.fill(x + 1, y + 1, x2 - 2, y + 2, HIGHLIGHT);
		graphics.fill(x + 1, y + 1, x + 2, y2 - 2, HIGHLIGHT);
		graphics.fill(x + 2, y2 - 2, x2 - 1, y2 - 1, SHADE);
		graphics.fill(x2 - 2, y + 2, x2 - 1, y2 - 1, SHADE);

		Font font = Minecraft.getInstance().font;
		Component label = getMessage();
		graphics.text(font, label, x + (getWidth() - font.width(label) + 1) / 2, y + (getHeight() - 8) / 2, LABEL_COLOR, false);
	}
}

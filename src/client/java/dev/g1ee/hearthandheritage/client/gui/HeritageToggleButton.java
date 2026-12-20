package dev.g1ee.hearthandheritage.client.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The 20x18 button that toggles the heritage panel. It is built only from vanilla sprites: the frame
 * (outline, highlight, shadow, and the blue hover state) is cut from the vanilla recipe book button
 * sprite, the book icon in its middle is left out, and the vanilla HUD heart is drawn there instead,
 * so it reads as a recipe-book-style button without being mistaken for the recipe book.
 */
public class HeritageToggleButton extends Button {
	public static final int WIDTH = 20;
	public static final int HEIGHT = 18;

	private static final Identifier FRAME = Identifier.withDefaultNamespace("recipe_book/button");
	private static final Identifier FRAME_HIGHLIGHTED = Identifier.withDefaultNamespace("recipe_book/button_highlighted");
	private static final Identifier HEART_CONTAINER = Identifier.withDefaultNamespace("hud/heart/container");
	private static final Identifier HEART = Identifier.withDefaultNamespace("hud/heart/full");
	// Interior colours of the vanilla recipe book button sprites (normal / highlighted).
	private static final int FILL = 0xFFC6C6C6;
	private static final int FILL_HIGHLIGHTED = 0xFF8892C9;

	public static final Component LABEL = Component.translatable("gui.hearth_and_heritage.heritage_button");

	public HeritageToggleButton(int x, int y, OnPress onPress) {
		super(x, y, WIDTH, HEIGHT, LABEL, onPress, DEFAULT_NARRATION);
		setTooltip(Tooltip.create(LABEL));
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		boolean hi = isHoveredOrFocused();
		Identifier frame = hi ? FRAME_HIGHLIGHTED : FRAME;
		int x = getX();
		int y = getY();
		// 2px frame strips from the vanilla sprite: top, bottom, left, right.
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, frame, WIDTH, HEIGHT, 0, 0, x, y, WIDTH, 2);
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, frame, WIDTH, HEIGHT, 0, HEIGHT - 2, x, y + HEIGHT - 2, WIDTH, 2);
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, frame, WIDTH, HEIGHT, 0, 2, x, y + 2, 2, HEIGHT - 4);
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, frame, WIDTH, HEIGHT, WIDTH - 2, 2, x + WIDTH - 2, y + 2, 2, HEIGHT - 4);
		graphics.fill(x + 2, y + 2, x + WIDTH - 2, y + HEIGHT - 2, hi ? FILL_HIGHLIGHTED : FILL);
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, HEART_CONTAINER, x + 5, y + 4, 9, 9);
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, HEART, x + 5, y + 4, 9, 9);
	}
}

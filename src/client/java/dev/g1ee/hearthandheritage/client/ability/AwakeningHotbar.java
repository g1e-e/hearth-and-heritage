package dev.g1ee.hearthandheritage.client.ability;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import org.jspecify.annotations.Nullable;

/**
 * Layout and graphic of the vertical awakening hotbar: vertically centred on the right edge of the
 * screen, flush with it, one slot per awakening skill.
 *
 * <p>Drawn with the vanilla {@code hud/hotbar} and {@code hud/hotbar_selection} sprites: the 1px
 * start frame, {@code slots} 20px wells and the 1px end cap of the 9-slot hotbar sprite, rotated
 * -90 degrees so the sprite's top edge faces the screen centre. Texture U is mirrored (not the quad)
 * so the highlight edge sits at the top and the shade edge at the bottom. Slot 0 is at the top.
 */
public final class AwakeningHotbar {
	private static final Identifier HOTBAR_SPRITE = Identifier.withDefaultNamespace("hud/hotbar");
	private static final Identifier HOTBAR_SELECTION_SPRITE = Identifier.withDefaultNamespace("hud/hotbar_selection");
	private static final int SPRITE_WIDTH = 182;
	private static final int SPRITE_HEIGHT = 22;
	/** Thickness of the bar on screen (the sprite height after the rotation). */
	public static final int BAR_THICKNESS = 22;
	private static final int ITEM_INSET = 3;
	public static final int SLOT_STEP = 20;

	private AwakeningHotbar() {
	}

	/** Bar length along the screen: start frame, the wells and the end cap. */
	public static int barLength(int slots) {
		return 1 + slots * SLOT_STEP + 1;
	}

	public static int barX(int guiWidth) {
		return guiWidth - BAR_THICKNESS;
	}

	/** Vertically centred, but never above the status-effect icons vanilla draws top right. */
	public static int barY(Minecraft minecraft, @Nullable LocalPlayer player, int guiHeight, int slots) {
		int length = barLength(slots);
		int centred = (guiHeight - length) / 2;
		int y = player == null ? centred : Math.max(centred, effectsBottom(minecraft, player));
		if (y + length > guiHeight) {
			y = guiHeight - length; // on a short or high-scale GUI keep as much of it visible as possible
		}
		return Math.max(0, y);
	}

	public static int itemX(int guiWidth) {
		return barX(guiWidth) + ITEM_INSET;
	}

	public static int itemY(int barY, int slot) {
		return barY + ITEM_INSET + slot * SLOT_STEP;
	}

	/** The bar and, if {@code selectedSlot} is in range, the selection frame. Icons are drawn by the caller. */
	public static void drawBar(GuiGraphicsExtractor graphics, int x0, int y0, int slots, int selectedSlot) {
		int slotsLength = 1 + slots * SLOT_STEP;
		graphics.pose().pushMatrix();
		// Rotate -90 degrees: local x runs up the screen from the bottom end, local y runs left to right.
		graphics.pose().translate(x0, y0 + barLength(slots));
		graphics.pose().rotate((float) (-Math.PI / 2.0));
		// End cap at the screen bottom, then the wells with U reversed so the highlight frame is at the top.
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, HOTBAR_SPRITE, SPRITE_WIDTH, SPRITE_HEIGHT, SPRITE_WIDTH - 1, 0, 0, 0, 1, SPRITE_HEIGHT);
		blitSpriteFlipU(graphics, HOTBAR_SPRITE, SPRITE_WIDTH, SPRITE_HEIGHT, 0, 0, 1, 0, slotsLength, SPRITE_HEIGHT);
		if (selectedSlot >= 0 && selectedSlot < slots) {
			// Screen slot i (top to bottom) is local slot (slots - 1 - i), since local x runs upward.
			int localSlot = slots - 1 - selectedSlot;
			blitSpriteFlipU(graphics, HOTBAR_SELECTION_SPRITE, 24, 23, 0, 0, -1 + localSlot * SLOT_STEP, -1, 24, 23);
		}
		graphics.pose().popMatrix();
	}

	/**
	 * Blits a sprite region with U reversed, one 1px column at a time. After the rotation U is the
	 * on-screen vertical axis, so this mirrors top to bottom without a negative scale (which would cull).
	 */
	private static void blitSpriteFlipU(GuiGraphicsExtractor graphics, Identifier sprite, int spriteWidth, int spriteHeight,
			int textureX, int textureY, int x, int y, int width, int height) {
		for (int i = 0; i < width; i++) {
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, spriteWidth, spriteHeight, textureX + width - 1 - i, textureY, x + i, y, 1, height);
		}
	}

	private static int effectsBottom(Minecraft minecraft, LocalPlayer player) {
		boolean beneficial = false;
		boolean harmful = false;
		for (MobEffectInstance effect : player.getActiveEffects()) {
			if (effect.showIcon()) {
				if (effect.getEffect().value().isBeneficial()) {
					beneficial = true;
				} else {
					harmful = true;
				}
			}
		}
		int y = 1 + (minecraft.isDemo() ? 15 : 0);
		if (harmful) {
			return y + 26 + 24 + 1;
		}
		return beneficial ? y + 24 + 1 : y;
	}
}

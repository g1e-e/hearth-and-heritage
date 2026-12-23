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
 *
 * <p>The first slot can be drawn separately above the bar, as vanilla draws the offhand slot beside
 * its hotbar: the box of the offhand sprite with the same gap.
 */
public final class AwakeningHotbar {
	private static final Identifier HOTBAR_SPRITE = Identifier.withDefaultNamespace("hud/hotbar");
	private static final Identifier HOTBAR_SELECTION_SPRITE = Identifier.withDefaultNamespace("hud/hotbar_selection");
	private static final Identifier OFFHAND_SPRITE = Identifier.withDefaultNamespace("hud/hotbar_offhand_left");
	/** Where vanilla puts the offhand box: 22px long and 7px from the hotbar. */
	private static final int SEPARATE_LENGTH = 22;
	private static final int SEPARATE_GAP = 7;
	private static final int SPRITE_WIDTH = 182;
	private static final int SPRITE_HEIGHT = 22;
	/** Thickness of the bar on screen (the sprite height after the rotation). */
	public static final int BAR_THICKNESS = 22;
	private static final int ITEM_INSET = 3;
	public static final int SLOT_STEP = 20;

	private AwakeningHotbar() {
	}

	/** How far the bar starts below the top of the whole hotbar. */
	private static int barOffset(boolean separate) {
		return separate ? SEPARATE_LENGTH + SEPARATE_GAP : 0;
	}

	/** Length along the screen of everything drawn, the separate slot included. */
	private static int length(int slots, boolean separate) {
		return separate ? barOffset(true) + (slots > 1 ? barLength(slots - 1) : -SEPARATE_GAP) : barLength(slots);
	}

	/** Bar length along the screen: start frame, the wells and the end cap. */
	private static int barLength(int slots) {
		return 1 + slots * SLOT_STEP + 1;
	}

	public static int barX(int guiWidth) {
		return guiWidth - BAR_THICKNESS;
	}

	/** Vertically centred, but never above the status-effect icons vanilla draws top right. */
	public static int barY(Minecraft minecraft, @Nullable LocalPlayer player, int guiHeight, int slots, boolean separate) {
		int length = length(slots, separate);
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

	public static int itemY(int topY, int slot, boolean separate) {
		if (!separate || slot == 0) {
			return topY + ITEM_INSET + slot * SLOT_STEP;
		}
		return topY + barOffset(true) + ITEM_INSET + (slot - 1) * SLOT_STEP;
	}

	/** The hotbar and the selection frame. Icons are drawn by the caller. */
	public static void draw(GuiGraphicsExtractor graphics, int x0, int y0, int slots, boolean separate, int selectedSlot) {
		if (!separate) {
			drawBar(graphics, x0, y0, slots, selectedSlot);
			return;
		}
		drawSeparateSlot(graphics, x0, y0, selectedSlot == 0);
		if (slots > 1) {
			drawBar(graphics, x0, y0 + barOffset(true), slots - 1, selectedSlot - 1);
		}
	}

	private static void drawSeparateSlot(GuiGraphicsExtractor graphics, int x0, int y0, boolean selected) {
		graphics.pose().pushMatrix();
		graphics.pose().translate(x0, y0 + SEPARATE_LENGTH);
		graphics.pose().rotate((float) (-Math.PI / 2.0));
		blitSpriteFlipU(graphics, OFFHAND_SPRITE, 29, 24, 0, 1, 0, 0, SEPARATE_LENGTH, SPRITE_HEIGHT);
		if (selected) {
			blitSpriteFlipU(graphics, HOTBAR_SELECTION_SPRITE, 24, 23, 0, 0, -1, -1, 24, 23);
		}
		graphics.pose().popMatrix();
	}

	private static void drawBar(GuiGraphicsExtractor graphics, int x0, int y0, int slots, int selectedSlot) {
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

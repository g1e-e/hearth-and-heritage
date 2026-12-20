package dev.g1ee.hearthandheritage.client.artifice;

import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import org.jspecify.annotations.Nullable;

/**
 * Shared layout and graphic for the in-game vertical Artifice hotbar: vertically centred
 * on the right edge of the screen, flush with it (no margin). Inventory Artifice slots live in a
 * separate {@link dev.g1ee.hearthandheritage.client.gui.ArtificePanel}, not on this bar.
 *
 * <p>Drawn with the vanilla {@code hud/hotbar} and {@code hud/hotbar_selection} sprites: the first
 * 1px frame plus {@link ArtificeSlot#COUNT} 20px wells of the 9-slot hotbar sprite, plus its 1px
 * end cap, rotated -90 degrees so the
 * sprite's top edge faces left (toward the screen centre) and its bottom edge sits on the screen
 * edge. The sprite's U axis (on-screen vertical after that rotation) is then mirrored by flipping
 * texture U, not the quad, so the highlight edge sits at the top and the shade edge at the bottom
 * while left and right are unchanged. Slot 0 stays at the top, items stay upright, and slot
 * positions are unchanged.
 */
public final class ArtificeHotbar {
	private static final Identifier HOTBAR_SPRITE = Identifier.withDefaultNamespace("hud/hotbar");
	private static final Identifier HOTBAR_SELECTION_SPRITE = Identifier.withDefaultNamespace("hud/hotbar_selection");
	private static final int SPRITE_WIDTH = 182;
	private static final int SPRITE_HEIGHT = 22;
	/** Thickness of the bar on screen (sprite height after the -90° rotation). */
	public static final int BAR_THICKNESS = 22;
	private static final int SLOTS_LENGTH = 1 + ArtificeSlot.COUNT * 20; // left frame + COUNT wells
	/** Bar length along the screen: the slotted region plus the 1px end cap. */
	public static final int BAR_LENGTH = SLOTS_LENGTH + 1;
	private static final int ITEM_INSET = 3;
	private static final int SLOT_STEP = 20;

	private ArtificeHotbar() {
	}

	/** Screen X of the bar's left edge (flush with the right edge of the GUI). */
	public static int barX(int guiWidth) {
		return guiWidth - BAR_THICKNESS;
	}

	/** Vertically centred, but never above the bottom of the status-effect icons vanilla draws top-right. */
	public static int barY(Minecraft minecraft, @Nullable LocalPlayer player, int guiHeight) {
		int centred = (guiHeight - BAR_LENGTH) / 2;
		int y = player == null ? centred : Math.max(centred, effectsBottom(minecraft, player));
		// On a short or high-scale GUI the bar can exceed the screen; keep as much of it visible as possible.
		if (y + BAR_LENGTH > guiHeight) {
			y = guiHeight - BAR_LENGTH;
		}
		return Math.max(0, y);
	}

	public static int itemX(int guiWidth) {
		return barX(guiWidth) + ITEM_INSET;
	}

	public static int itemY(int barY, int slot) {
		return barY + ITEM_INSET + slot * SLOT_STEP;
	}

	/**
	 * The vertical hotbar sprite and, if {@code selectedSlot} is in range, the selection frame.
	 * Does not draw items; the HUD and the inventory each draw those themselves.
	 */
	public static void drawBar(GuiGraphicsExtractor graphics, int x0, int y0, int selectedSlot) {
		graphics.pose().pushMatrix();
		// rotate -90 degrees: local x runs up the screen from the bottom end, local y runs left-to-right,
		// so the sprite's top (local y = 0) is the bar's left edge and its bottom is the screen edge.
		// The composite along local x is then U-flipped (texture only, not the quad) so the framed
		// highlight end sits at the top and the shade/cut end at the bottom. Slot item positions
		// stay exactly as they were.
		graphics.pose().translate(x0, y0 + BAR_LENGTH);
		graphics.pose().rotate((float) (-Math.PI / 2.0));
		// Flipped composite: vanilla right cap at local x = 0 (screen bottom), then the slotted
		// region with U reversed so texture x 0 (highlight frame) is at the screen top.
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, HOTBAR_SPRITE, SPRITE_WIDTH, SPRITE_HEIGHT, SPRITE_WIDTH - 1, 0, 0, 0, 1, SPRITE_HEIGHT);
		blitSpriteFlipU(graphics, HOTBAR_SPRITE, SPRITE_WIDTH, SPRITE_HEIGHT, 0, 0, 1, 0, SLOTS_LENGTH, SPRITE_HEIGHT);
		// screen slot i (top to bottom) is sprite slot (COUNT - 1 - i) because local x runs upward.
		// The selection frame also has a brighter leading U edge, which becomes top/bottom on
		// screen, so it is U-flipped the same way. Its quad stays on the selected slot.
		if (selectedSlot >= 0 && selectedSlot < ArtificeSlot.COUNT) {
			int spriteSlot = ArtificeSlot.COUNT - 1 - selectedSlot;
			blitSpriteFlipU(graphics, HOTBAR_SELECTION_SPRITE, 24, 23, 0, 0, -1 + spriteSlot * SLOT_STEP, -1, 24, 23);
		}
		graphics.pose().popMatrix();
	}

	/**
	 * Blit a sprite sub-rectangle with U reversed. After the bar's -90° rotation, U is the
	 * on-screen vertical axis, so this mirrors highlight/shade top-to-bottom without flipping
	 * left and right and without a negative-scale transform that would back-face cull.
	 */
	private static void blitSpriteFlipU(GuiGraphicsExtractor graphics, Identifier sprite, int spriteWidth, int spriteHeight, int textureX, int textureY, int x, int y, int width, int height) {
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

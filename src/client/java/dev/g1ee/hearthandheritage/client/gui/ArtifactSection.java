package dev.g1ee.hearthandheritage.client.gui;

import dev.g1ee.hearthandheritage.client.kindling.ClientKindling;
import dev.g1ee.hearthandheritage.client.mixin.SlotAccessor;
import dev.g1ee.hearthandheritage.kindling.Artifact;
import dev.g1ee.hearthandheritage.kindling.ArtifactSlot;
import dev.g1ee.hearthandheritage.kindling.Artifacts;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * The part of the heritage panel that shows a Kindling's artifact slots and attunement. The equipped
 * slots are real menu slots, so the inventory screen draws and handles their items; this places them
 * and draws what is around them. The Hearth's attuned slot sits apart on the left, like the offhand
 * slot does from the hotbar, and is only a picture: there is no item in it to take.
 */
final class ArtifactSection {
	private static final Identifier SLOT_SPRITE = Identifier.withDefaultNamespace("container/slot");
	private static final Identifier HIGHLIGHT_BACK_SPRITE = Identifier.withDefaultNamespace("container/slot_highlight_back");
	private static final Identifier HIGHLIGHT_FRONT_SPRITE = Identifier.withDefaultNamespace("container/slot_highlight_front");
	private static final Component NO_ARTIFACT = Component.translatable("gui.hearth_and_heritage.kindling.no_artifact");
	private static final int SLOT = 18;
	private static final int ATTUNED_GAP = 7;
	private static final int TEXT_Y = 23;
	private static final int BAR_Y = 34;
	private static final int BAR_WIDTH = 100;
	/** Total height, so the panel knows where its buttons can start. */
	static final int HEIGHT = 40;

	private static final int TEXT_COLOR = 0xFFA0A0A0;
	private static final int ATTUNED_COLOR = 0xFFFFAA00;
	private static final int BAR_BACK = 0xFF000000;
	private static final int BAR_FILL = 0xFFFF8C1A;
	private static final int ATTUNED_TINT = 0x60FFAA00;

	private final InventoryMenu menu;
	/** Centre of the panel and top of this section, on screen. */
	private int centerX;
	private int y;

	ArtifactSection(InventoryMenu menu) {
		this.menu = menu;
	}

	private List<ArtifactSlot> slots() {
		return menu.slots.stream().filter(ArtifactSlot.class::isInstance).map(ArtifactSlot.class::cast).filter(ArtifactSlot::isUnlocked).toList();
	}

	/** Moves the menu slots to where this section draws their wells, and shows or hides them. */
	void layout(int centerX, int y, int leftPos, int topPos, boolean shown) {
		this.centerX = centerX;
		this.y = y;
		int x = rowX() + (ClientKindling.isHearth() ? SLOT + ATTUNED_GAP : 0);
		for (Slot slot : menu.slots) {
			if (slot instanceof ArtifactSlot artifactSlot) {
				artifactSlot.setShown(shown);
				SlotAccessor position = (SlotAccessor) slot;
				position.hearthAndHeritage$setX(x + 1 + slot.getContainerSlot() * SLOT - leftPos);
				position.hearthAndHeritage$setY(y + 1 - topPos);
			}
		}
	}

	/** Left edge of the whole row of slots. */
	private int rowX() {
		int width = slots().size() * SLOT + (ClientKindling.isHearth() ? SLOT + ATTUNED_GAP : 0);
		return centerX - width / 2;
	}

	/** The equipped slot at this point on screen, or null. */
	@Nullable Slot slotAt(double mouseX, double mouseY, int leftPos, int topPos) {
		for (ArtifactSlot slot : slots()) {
			if (mouseX >= leftPos + slot.x - 1 && mouseX < leftPos + slot.x + 17 && mouseY >= topPos + slot.y - 1 && mouseY < topPos + slot.y + 17) {
				return slot;
			}
		}
		return null;
	}

	void drawBackground(GuiGraphicsExtractor graphics, Font font, int leftPos, int topPos) {
		List<ArtifactSlot> slots = slots();
		for (ArtifactSlot slot : slots) {
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_SPRITE, leftPos + slot.x - 1, topPos + slot.y - 1, SLOT, SLOT);
		}
		if (ClientKindling.isHearth()) {
			int x = rowX();
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_SPRITE, x, y, SLOT, SLOT);
			graphics.fill(x + 1, y + 1, x + 17, y + 17, ATTUNED_TINT);
			ClientKindling.attuned().ifPresent(artifact -> graphics.item(artifact.item().getDefaultInstance(), x + 1, y + 1));
			centered(graphics, font, Component.translatable("gui.hearth_and_heritage.kindling.attuned", ClientKindling.attunedName()), ATTUNED_COLOR);
			return;
		}
		Artifact artifact = slots.isEmpty() ? null : Artifacts.of(slots.getFirst().getItem());
		if (artifact == null) {
			centered(graphics, font, NO_ARTIFACT, TEXT_COLOR);
			return;
		}
		float progress = ClientKindling.progress(artifact);
		// Rounded down, so it never says 100% early.
		String percent = String.format(Locale.ROOT, "%.1f", Math.floor(progress * 1000.0) / 10.0);
		centered(graphics, font, Component.translatable("gui.hearth_and_heritage.kindling.attunement", percent), TEXT_COLOR);
		int barX = centerX - BAR_WIDTH / 2;
		graphics.fill(barX, y + BAR_Y, barX + BAR_WIDTH, y + BAR_Y + 4, BAR_BACK);
		graphics.fill(barX + 1, y + BAR_Y + 1, barX + 1 + Math.round((BAR_WIDTH - 2) * progress), y + BAR_Y + 3, BAR_FILL);
	}

	/** When the panel covers the inventory it also covers the slots' items, so they are drawn again on top. */
	void drawCoveredItems(GuiGraphicsExtractor graphics, Font font, int mouseX, int mouseY, int leftPos, int topPos) {
		Slot hovered = slotAt(mouseX, mouseY, leftPos, topPos);
		for (ArtifactSlot slot : slots()) {
			int x = leftPos + slot.x;
			int itemY = topPos + slot.y;
			if (slot == hovered) {
				graphics.blitSprite(RenderPipelines.GUI_TEXTURED, HIGHLIGHT_BACK_SPRITE, x - 4, itemY - 4, 24, 24);
			}
			ItemStack stack = slot.getItem();
			graphics.item(stack, x, itemY);
			graphics.itemDecorations(font, stack, x, itemY);
			if (slot == hovered) {
				graphics.blitSprite(RenderPipelines.GUI_TEXTURED, HIGHLIGHT_FRONT_SPRITE, x - 4, itemY - 4, 24, 24);
			}
		}
	}

	private void centered(GuiGraphicsExtractor graphics, Font font, Component text, int color) {
		graphics.text(font, text, centerX - font.width(text) / 2, y + TEXT_Y, color, false);
	}
}

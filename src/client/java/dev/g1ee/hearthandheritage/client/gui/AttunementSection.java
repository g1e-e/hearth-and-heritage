package dev.g1ee.hearthandheritage.client.gui;

import dev.g1ee.hearthandheritage.client.kindling.ClientKindling;
import dev.g1ee.hearthandheritage.kindling.Artifact;
import dev.g1ee.hearthandheritage.kindling.Artifacts;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/** The part of the heritage panel that shows a Kindling's attunement, or what The Hearth is attuned to. */
final class AttunementSection {
	/** Total height, so the panel knows where its buttons can start. */
	static final int HEIGHT = 16;

	private static final Component NO_ARTIFACT = Component.translatable("gui.hearth_and_heritage.kindling.no_artifact");
	private static final int BAR_Y = 11;
	private static final int BAR_WIDTH = 100;
	private static final int TEXT_COLOR = 0xFFA0A0A0;
	private static final int ATTUNED_COLOR = 0xFFFFAA00;
	private static final int BAR_BACK = 0xFF000000;
	private static final int BAR_FILL = 0xFFFF8C1A;

	private AttunementSection() {
	}

	static void draw(GuiGraphicsExtractor graphics, Font font, int centerX, int y) {
		if (ClientKindling.isHearth()) {
			centered(graphics, font, Component.translatable("gui.hearth_and_heritage.kindling.attuned", ClientKindling.attunedName()), centerX, y, ATTUNED_COLOR);
			return;
		}
		LocalPlayer player = Minecraft.getInstance().player;
		Artifact artifact = player == null ? null : Artifacts.of(Kindling.equipped(player).getItem(0));
		if (artifact == null) {
			centered(graphics, font, NO_ARTIFACT, centerX, y, TEXT_COLOR);
			return;
		}
		float progress = ClientKindling.progress(artifact);
		// Rounded down, so it never says 100% early.
		String percent = String.format(Locale.ROOT, "%.1f", Math.floor(progress * 1000.0) / 10.0);
		centered(graphics, font, Component.translatable("gui.hearth_and_heritage.kindling.attunement", percent), centerX, y, TEXT_COLOR);
		int barX = centerX - BAR_WIDTH / 2;
		graphics.fill(barX, y + BAR_Y, barX + BAR_WIDTH, y + BAR_Y + 4, BAR_BACK);
		graphics.fill(barX + 1, y + BAR_Y + 1, barX + 1 + Math.round((BAR_WIDTH - 2) * progress), y + BAR_Y + 3, BAR_FILL);
	}

	private static void centered(GuiGraphicsExtractor graphics, Font font, Component text, int centerX, int y, int color) {
		graphics.text(font, text, centerX - font.width(text) / 2, y, color, false);
	}
}

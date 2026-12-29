package dev.g1ee.hearthandheritage.client.ember;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritage;
import dev.g1ee.hearthandheritage.ember.Ember;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.util.Locale;

/**
 * The flame gauge on the right side of the screen: a flame that burns down with the fuel, as in a furnace, and the
 * time it still lasts. Without fuel only a spark is left in it. It turns blue on the way to becoming a Soul Ember.
 */
final class FlameGauge {
	private static final Identifier EMPTY = HearthAndHeritage.id("hud/ember/empty");
	private static final Identifier FLAME = HearthAndHeritage.id("hud/ember/flame");
	private static final Identifier SPARK = HearthAndHeritage.id("hud/ember/spark");
	private static final Identifier SOUL_FLAME = HearthAndHeritage.id("hud/ember/soul_flame");
	private static final Identifier SOUL_SPARK = HearthAndHeritage.id("hud/ember/soul_spark");
	private static final int WIDTH = 20;
	private static final int HEIGHT = 28;
	private static final int MARGIN = 6;
	private static final int TEXT_COLOR = 0xFFFFC04D;
	private static final int SOUL_TEXT_COLOR = 0xFF62E6EE;

	private FlameGauge() {
	}

	static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null || minecraft.options.hideGui || minecraft.player.isSpectator() || ClientHeritage.active() != Ember.HERITAGE) {
			return;
		}
		int right = graphics.guiWidth() - MARGIN;
		int x = right - WIDTH;
		int y = (graphics.guiHeight() - HEIGHT) / 2;
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, EMPTY, x, y, WIDTH, HEIGHT);
		boolean soul = ClientEmber.isSoul();
		int ticks = ClientEmber.fuelTicks();
		if (ticks <= 0) {
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, soul ? SOUL_SPARK : SPARK, x, y, WIDTH, HEIGHT);
			return;
		}
		int lit = Math.clamp((int) Math.ceil(HEIGHT * ClientEmber.fuelFraction()), 4, HEIGHT);
		if (!soul) {
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, FLAME, WIDTH, HEIGHT, 0, HEIGHT - lit, x, y + HEIGHT - lit, WIDTH, lit);
		}
		// Rises from the bottom of the flame.
		int blue = soul ? lit : (int) Math.ceil(lit * ClientEmber.soulFraction());
		if (blue > 0) {
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SOUL_FLAME, WIDTH, HEIGHT, 0, HEIGHT - blue, x, y + HEIGHT - blue, WIDTH, blue);
		}
		Font font = minecraft.font;
		String time = time(ticks);
		int textWidth = font.width(time);
		// Under the middle of the flame, unless that would leave the screen.
		graphics.text(font, time, Math.min(x + (WIDTH - textWidth) / 2 + 1, graphics.guiWidth() - 2 - textWidth), y + HEIGHT + 3, soul ? SOUL_TEXT_COLOR : TEXT_COLOR, true);
	}

	private static String time(int ticks) {
		int seconds = (ticks + 19) / 20;
		return seconds >= 3600
				? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
				: String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
	}
}

package dev.g1ee.hearthandheritage.client.gui;

import dev.g1ee.hearthandheritage.client.heritage.ClientHeritageHud;
import dev.g1ee.hearthandheritage.client.heritage.HeritageHudButton;
import dev.g1ee.hearthandheritage.client.heritage.HeritageHudData;
import dev.g1ee.hearthandheritage.heritage.HeritageTier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.gui.components.events.AbstractContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The heritage panel drawn to the right of the survival inventory. It reuses the vanilla recipe book
 * panel texture (textures/gui/recipe_book.png, same 147x166 region the recipe book draws) and the
 * vanilla recipe book page-arrow sprites, so it matches the recipe book exactly.
 */
public class HeritagePanel extends AbstractContainerEventHandler implements Renderable, NarratableEntry {
	public static final int WIDTH = 147;
	public static final int HEIGHT = 166;
	/** Gap between the inventory and the panel (vanilla leaves ~2px between the recipe book and the inventory). */
	public static final int GAP = 2;
	/** Size of the tab button that opens and closes the panel. */
	public static final int TAB_WIDTH = 12;
	public static final int TAB_HEIGHT = 20;
	public static final Component LABEL = Component.translatable("gui.hearth_and_heritage.heritage_button");

	private static final Identifier RECIPE_BOOK_LOCATION = Identifier.withDefaultNamespace("textures/gui/recipe_book.png");
	private static final WidgetSprites PAGE_FORWARD_SPRITES = new WidgetSprites(
		Identifier.withDefaultNamespace("recipe_book/page_forward"), Identifier.withDefaultNamespace("recipe_book/page_forward_highlighted"));
	private static final WidgetSprites PAGE_BACKWARD_SPRITES = new WidgetSprites(
		Identifier.withDefaultNamespace("recipe_book/page_backward"), Identifier.withDefaultNamespace("recipe_book/page_backward_highlighted"));
	private static final Component NO_HERITAGE = Component.translatable("heritage.hearth_and_heritage.none");
	private static final Component NO_TIER = Component.translatable("heritage.hearth_and_heritage.tier.none");

	private static final int INNER_X = 8;
	private static final int INNER_WIDTH = WIDTH - 16;
	private static final int NAME_Y = 10;
	private static final int BUTTONS_Y = 48;
	private static final int BUTTON_HEIGHT = 20;
	private static final int BUTTON_STEP = 22;
	private static final int BUTTONS_PER_PAGE = 4;
	/** With the artifact slots shown there is only room for two buttons under them. */
	private static final int ARTIFACTS_Y = 48;
	private static final int BUTTONS_Y_WITH_ARTIFACTS = ARTIFACTS_Y + ArtifactSection.HEIGHT + 4;
	private static final int BUTTONS_PER_PAGE_WITH_ARTIFACTS = 2;

	private static final int NAME_COLOR = 0xFFFFFFFF;
	private static final int TIER_COLOR = 0xFFA0A0A0;
	private static final int ASCENDED_COLOR = 0xFFFFAA00;
	private static final int EMPTY_COLOR = 0xFF808080;

	private final Font font;
	private final ArtifactSection artifacts;
	private int leftPos;
	private int topPos;
	private int x;
	private int y;
	private boolean visible;
	private boolean overlay;
	private int builtVersion = -1;
	private final List<Button> abilityButtons = new ArrayList<>();
	private final List<HeritageHudButton> abilityData = new ArrayList<>();
	private int page;
	private final ImageButton forwardButton;
	private final ImageButton backButton;
	private boolean focused;

	public HeritagePanel(Font font, InventoryMenu menu) {
		this.font = font;
		this.artifacts = new ArtifactSection(menu);
		this.forwardButton = new ImageButton(0, 0, 12, 17, PAGE_FORWARD_SPRITES, b -> turnPage(1), Component.translatable("gui.recipebook.next_page"));
		this.forwardButton.setTooltip(Tooltip.create(Component.translatable("gui.recipebook.next_page")));
		this.backButton = new ImageButton(0, 0, 12, 17, PAGE_BACKWARD_SPRITES, b -> turnPage(-1), Component.translatable("gui.recipebook.previous_page"));
		this.backButton.setTooltip(Tooltip.create(Component.translatable("gui.recipebook.previous_page")));
	}

	/** @param leftPos the inventory's own position, which slots are placed relative to */
	public void setPosition(int x, int y, int leftPos, int topPos) {
		this.x = x;
		this.y = y;
		this.leftPos = leftPos;
		this.topPos = topPos;
		artifacts.layout(x + WIDTH / 2, y + ARTIFACTS_Y, leftPos, topPos, visible && showsArtifacts());
		layoutButtons();
	}

	private static boolean showsArtifacts() {
		HeritageHudData data = ClientHeritageHud.get();
		return data != null && data.artifactSlots();
	}

	private static int buttonsPerPage() {
		return showsArtifacts() ? BUTTONS_PER_PAGE_WITH_ARTIFACTS : BUTTONS_PER_PAGE;
	}

	/** The artifact slot at this point on screen, or null. */
	public @Nullable Slot artifactSlotAt(double mouseX, double mouseY) {
		return visible && showsArtifacts() ? artifacts.slotAt(mouseX, mouseY, leftPos, topPos) : null;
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

	/** True when the screen is too narrow to fit the panel beside the inventory, so it is drawn over it. */
	public boolean isOverlay() {
		return overlay;
	}

	public void setOverlay(boolean overlay) {
		this.overlay = overlay;
	}

	private int pageCount() {
		return Math.max(1, (abilityButtons.size() + buttonsPerPage() - 1) / buttonsPerPage());
	}

	private void turnPage(int delta) {
		page = Math.clamp(page + delta, 0, pageCount() - 1);
		layoutButtons();
	}

	/** Rebuild the ability buttons if the heritage data changed since the last build. */
	private void refreshFromData() {
		if (builtVersion == ClientHeritageHud.version()) {
			return;
		}
		builtVersion = ClientHeritageHud.version();
		abilityButtons.clear();
		abilityData.clear();
		HeritageHudData data = ClientHeritageHud.get();
		if (data != null) {
			for (HeritageHudButton entry : data.buttons()) {
				Button button = Button.builder(labelFor(entry), b -> entry.onPress().run())
					.bounds(0, 0, INNER_WIDTH, BUTTON_HEIGHT)
					.build();
				if (entry.tooltip() != null) {
					button.setTooltip(Tooltip.create(entry.tooltip()));
				}
				abilityButtons.add(button);
				abilityData.add(entry);
			}
		}
		page = Math.clamp(page, 0, pageCount() - 1);
		layoutButtons();
	}

	private static Component labelFor(HeritageHudButton entry) {
		return entry.isToggle()
			? CommonComponents.optionStatus(entry.label(), entry.toggleState().getAsBoolean())
			: entry.label();
	}

	private void layoutButtons() {
		int perPage = buttonsPerPage();
		int buttonsY = showsArtifacts() ? BUTTONS_Y_WITH_ARTIFACTS : BUTTONS_Y;
		for (int i = 0; i < abilityButtons.size(); i++) {
			Button button = abilityButtons.get(i);
			int indexOnPage = i - page * perPage;
			boolean onPage = indexOnPage >= 0 && indexOnPage < perPage;
			button.visible = onPage;
			button.setSize(INNER_WIDTH, BUTTON_HEIGHT);
			button.setPosition(x + INNER_X, y + buttonsY + BUTTON_STEP * Math.max(0, indexOnPage));
		}
		// Same arrow positions the vanilla recipe book page uses.
		forwardButton.setPosition(x + 93, y + 137);
		backButton.setPosition(x + 38, y + 137);
		boolean paged = pageCount() > 1;
		forwardButton.visible = paged && page < pageCount() - 1;
		backButton.visible = paged && page > 0;
	}

	private List<AbstractWidget> widgets() {
		List<AbstractWidget> list = new ArrayList<>(abilityButtons.size() + 2);
		for (Button b : abilityButtons) {
			if (b.visible) list.add(b);
		}
		if (forwardButton.visible) list.add(forwardButton);
		if (backButton.visible) list.add(backButton);
		return list;
	}

	@Override
	public List<? extends GuiEventListener> children() {
		return visible ? widgets() : List.of();
	}

	/**
	 * Background layer: panel texture and heritage name/tier. Drawn from the inventory's
	 * background pass so menu slots and items render on top of it. In overlay mode (screen too
	 * narrow) everything is drawn in {@link #extractRenderState} instead.
	 */
	public void extractBackgroundLayer(GuiGraphicsExtractor graphics) {
		if (!visible || overlay) {
			return;
		}
		drawBackground(graphics);
	}

	private void drawBackground(GuiGraphicsExtractor graphics) {
		refreshFromData();

		// Vanilla recipe book background, same region vanilla draws.
		graphics.blit(RenderPipelines.GUI_TEXTURED, RECIPE_BOOK_LOCATION, x, y, 1.0F, 1.0F, WIDTH, HEIGHT, 256, 256);
		// That texture has the search magnifier baked in at its top-left; paint over it with a plain
		// patch of the same texture's dark interior, since this panel has no search box.
		graphics.blit(RenderPipelines.GUI_TEXTURED, RECIPE_BOOK_LOCATION, x + 10, y + 14, 60.0F, 60.0F, 12, 12, 256, 256);

		HeritageHudData data = ClientHeritageHud.get();
		int textY = y + NAME_Y;
		if (data == null) {
			drawCentered(graphics, NO_HERITAGE.getVisualOrderText(), textY, EMPTY_COLOR);
			drawCentered(graphics, NO_TIER.getVisualOrderText(), textY + 12, EMPTY_COLOR);
		} else {
			List<FormattedCharSequence> nameLines = font.split(data.name(), INNER_WIDTH);
			int lines = Math.min(2, nameLines.size());
			for (int i = 0; i < lines; i++) {
				drawCentered(graphics, nameLines.get(i), textY + i * 10, NAME_COLOR);
			}
			int tierY = textY + lines * 10 + 2;
			HeritageTier tier = data.tier();
			if (tier == null) {
				drawCentered(graphics, NO_TIER.getVisualOrderText(), tierY, EMPTY_COLOR);
			} else {
				drawCentered(graphics, tier.displayName().getVisualOrderText(), tierY, tier.isAscended() ? ASCENDED_COLOR : TIER_COLOR);
			}
			if (data.subtitle() != null) {
				// Fits between the tier line and the ability buttons (y 48).
				FormattedCharSequence subtitle = font.split(data.subtitle(), INNER_WIDTH).getFirst();
				drawCentered(graphics, subtitle, tierY + 11, ASCENDED_COLOR);
			}
			if (data.artifactSlots()) {
				artifacts.drawBackground(graphics, font, leftPos, topPos);
			}
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		if (!visible) {
			return;
		}
		if (overlay) {
			drawBackground(graphics);
			if (showsArtifacts()) {
				artifacts.drawCoveredItems(graphics, font, mouseX, mouseY, leftPos, topPos);
			}
		} else {
			refreshFromData();
		}

		HeritageHudData data = ClientHeritageHud.get();
		if (data != null) {
			for (int i = 0; i < abilityButtons.size(); i++) {
				HeritageHudButton entry = abilityData.get(i);
				if (entry.isToggle()) {
					abilityButtons.get(i).setMessage(labelFor(entry));
				}
			}
		}

		for (AbstractWidget widget : widgets()) {
			widget.extractRenderState(graphics, mouseX, mouseY, a);
		}
		if (pageCount() > 1) {
			Component pageText = Component.translatable("gui.recipebook.page", page + 1, pageCount());
			int w = font.width(pageText);
			graphics.text(font, pageText, x - w / 2 + 73, y + 141, -1);
		}
	}

	private void drawCentered(GuiGraphicsExtractor graphics, FormattedCharSequence text, int textY, int color) {
		graphics.text(font, text, x + WIDTH / 2 - font.width(text) / 2, textY, color, false);
	}

	/** True anywhere over the visible panel. */
	public boolean containsPoint(double mouseX, double mouseY) {
		return visible && mouseX >= x && mouseX < x + WIDTH && mouseY >= y && mouseY < y + HEIGHT;
	}

	@Override
	public boolean isMouseOver(double mouseX, double mouseY) {
		// A screen gives a click to the widget under the mouse and nothing else, so the panel steps
		// aside over the artifact slots for the inventory screen to handle them.
		return containsPoint(mouseX, mouseY) && artifactSlotAt(mouseX, mouseY) == null;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (!visible) {
			return false;
		}
		// Clicks on empty panel space are swallowed so they don't count as "outside the inventory"
		// (which would drop a carried item), same as the recipe book.
		return super.mouseClicked(event, doubleClick) || containsPoint(event.x(), event.y());
	}

	@Override
	public void setFocused(boolean focused) {
		this.focused = focused;
	}

	@Override
	public boolean isFocused() {
		return focused;
	}

	@Override
	public NarrationPriority narrationPriority() {
		return NarrationPriority.NONE;
	}

	@Override
	public void updateNarration(NarrationElementOutput output) {
	}
}

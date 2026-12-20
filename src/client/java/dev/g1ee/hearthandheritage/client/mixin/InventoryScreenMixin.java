package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.client.artifice.ArtificeHotbar;
import dev.g1ee.hearthandheritage.client.artifice.ClientArtifice;
import dev.g1ee.hearthandheritage.client.artifice.ClientBeaconSettings;
import dev.g1ee.hearthandheritage.client.gui.ArtificePanel;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanel;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import dev.g1ee.hearthandheritage.client.gui.HeritageToggleButton;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritageHud;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.client.gui.screens.inventory.AbstractRecipeBookScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds the heritage panel and, for Artifice owners, a compact Artifice slot panel to the survival
 * inventory.
 *
 * <p>Layout, mirroring how vanilla makes room for the recipe book on the left:
 *  - no extra panels: vanilla layout, untouched.
 *  - Heritage and/or Artifice shown, recipe book closed: inventory plus the visible panels (with
 *    2px gaps) is centred in the space left of the in-game Artifice HUD, if that HUD is on.
 *  - recipe book also open: vanilla book/inventory positions, panels to the right of the inventory
 *    if the screen is wide enough; otherwise opening heritage closes the book (or vice versa).
 *  - screen too narrow: panels clamp to the right of the usable area and may overlay the inventory
 *    (like vanilla's narrow-screen recipe book overlay).
 *
 * <p>The Artifice panel sits directly to the right of the Heritage panel when that panel is open,
 * or directly to the right of the inventory when it is closed. It is shown only for Artifice owners.
 */
@Mixin(InventoryScreen.class)
public abstract class InventoryScreenMixin extends AbstractRecipeBookScreen<InventoryMenu> implements HeritagePanelHost {
	/** Toggle button offset inside the inventory: just right of the recipe book button (which is at leftPos + 104). */
	@Unique
	private static final int HEARTH_AND_HERITAGE$BUTTON_X = 128;
	@Unique
	private static final int HEARTH_AND_HERITAGE$BEACON_BUTTON_W = 100;

	@Unique
	private @Nullable HeritagePanel hearthAndHeritage$panel;
	@Unique
	private @Nullable ArtificePanel hearthAndHeritage$artificePanel;
	@Unique
	private @Nullable HeritageToggleButton hearthAndHeritage$toggle;
	@Unique
	private @Nullable AbstractWidget hearthAndHeritage$recipeButton;
	/** Beacon toggles, under the Artifice slot panel; shown only while the beacon is the selected Artifice item. */
	@Unique
	private @Nullable Button hearthAndHeritage$destructionButton;
	@Unique
	private @Nullable Button hearthAndHeritage$pickUpButton;

	private InventoryScreenMixin(InventoryMenu menu, RecipeBookComponent<?> book, Inventory inventory, Component title) {
		super(menu, book, inventory, title);
	}

	@Override
	public @Nullable HeritagePanel hearthAndHeritage$getPanel() {
		return hearthAndHeritage$panel;
	}

	@Override
	public @Nullable ArtificePanel hearthAndHeritage$getArtificePanel() {
		return hearthAndHeritage$artificePanel;
	}

	@Override
	public void hearthAndHeritage$relayout() {
		hearthAndHeritage$relayout(false);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void hearthAndHeritage$init(CallbackInfo ci) {
		if (this.minecraft.player == null || this.minecraft.player.hasInfiniteMaterials()) {
			return; // vanilla is switching to the creative inventory
		}
		hearthAndHeritage$recipeButton = null;
		for (GuiEventListener child : this.children()) {
			if (child instanceof ImageButton button
				&& ((ImageButtonAccessor) button).hearthAndHeritage$getSprites() == RecipeBookComponent.RECIPE_BUTTON_SPRITES) {
				hearthAndHeritage$recipeButton = button;
				break;
			}
		}
		hearthAndHeritage$panel = new HeritagePanel(this.font);
		this.addWidget(hearthAndHeritage$panel);
		hearthAndHeritage$artificePanel = new ArtificePanel();
		hearthAndHeritage$toggle = this.addRenderableWidget(new HeritageToggleButton(0, 0, b -> {
			ClientHeritageHud.setPanelOpen(!ClientHeritageHud.isPanelOpen());
			hearthAndHeritage$relayout(true);
		}));
		hearthAndHeritage$destructionButton = this.addRenderableWidget(Button.builder(Component.empty(), b -> ClientBeaconSettings.toggleDestruction())
				.bounds(0, 0, HEARTH_AND_HERITAGE$BEACON_BUTTON_W, 20).build());
		hearthAndHeritage$pickUpButton = this.addRenderableWidget(Button.builder(Component.empty(), b -> ClientBeaconSettings.togglePickUpItems())
				.bounds(0, 0, HEARTH_AND_HERITAGE$BEACON_BUTTON_W, 20).build());
		hearthAndHeritage$relayout(false);
	}

	/** Heritage and Artifice panel backgrounds, under the slots. */
	@Inject(method = "extractBackground", at = @At("TAIL"))
	private void hearthAndHeritage$panelBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a, CallbackInfo ci) {
		if (hearthAndHeritage$panel != null) {
			hearthAndHeritage$panel.extractBackgroundLayer(graphics);
		}
		if (hearthAndHeritage$artificePanel != null) {
			hearthAndHeritage$artificePanel.extractBackgroundLayer(graphics);
			hearthAndHeritage$layoutArtificeSlots();
		}
		hearthAndHeritage$updateBeaconButtons();
	}

	/** Labels, visibility (only while the beacon is the selected Artifice item) and position of the beacon toggles. */
	@Unique
	private void hearthAndHeritage$updateBeaconButtons() {
		if (hearthAndHeritage$destructionButton == null || hearthAndHeritage$pickUpButton == null || hearthAndHeritage$artificePanel == null) {
			return;
		}
		boolean show = hearthAndHeritage$artificePanel.isVisible() && ClientBeaconSettings.beaconSelected();
		hearthAndHeritage$destructionButton.visible = show;
		hearthAndHeritage$destructionButton.active = show;
		hearthAndHeritage$pickUpButton.visible = show;
		hearthAndHeritage$pickUpButton.active = show;
		hearthAndHeritage$destructionButton.setMessage(Component.translatable(ClientBeaconSettings.destruction()
				? "gui.hearth_and_heritage.destruction_on" : "gui.hearth_and_heritage.destruction_off"));
		hearthAndHeritage$pickUpButton.setMessage(Component.translatable(ClientBeaconSettings.pickUpItems()
				? "gui.hearth_and_heritage.pick_up_items_on" : "gui.hearth_and_heritage.pick_up_items_off"));
		// Directly under the Artifice slot panel, left edge aligned with it (kept on screen).
		int x = Math.max(0, Math.min(hearthAndHeritage$artificePanel.getX(), this.width - HEARTH_AND_HERITAGE$BEACON_BUTTON_W));
		int y = hearthAndHeritage$artificePanel.getY() + ArtificePanel.HEIGHT + 2;
		hearthAndHeritage$destructionButton.setPosition(x, y);
		hearthAndHeritage$pickUpButton.setPosition(x, y + 22);
	}

	@Inject(method = "onRecipeBookButtonClick", at = @At("TAIL"))
	private void hearthAndHeritage$afterRecipeBookToggle(CallbackInfo ci) {
		hearthAndHeritage$relayout(false);
	}

	/**
	 * @param heritageJustToggled true when the heritage button was just pressed; decides which of the
	 *                            heritage panel and the recipe book gives way when there isn't room for both.
	 */
	@Unique
	private void hearthAndHeritage$relayout(boolean heritageJustToggled) {
		if (hearthAndHeritage$panel == null || hearthAndHeritage$toggle == null || hearthAndHeritage$artificePanel == null) {
			return;
		}
		AbstractRecipeBookScreenAccessor self = (AbstractRecipeBookScreenAccessor) this;
		RecipeBookComponent<?> book = self.hearthAndHeritage$getRecipeBookComponent();
		boolean narrow = self.hearthAndHeritage$isWidthTooNarrow();
		boolean open = ClientHeritageHud.isPanelOpen();
		boolean owner = ClientArtifice.isLocalOwner();
		// Reserve the in-game HUD's 22px when Artifice is toggled on, so the new panel does not cover it.
		int hudReserve = ClientArtifice.isActive() ? ArtificeHotbar.BAR_THICKNESS : 0;
		int artificeW = owner ? ArtificePanel.WIDTH : 0;

		int rightExtras = 0;
		if (open) {
			rightExtras += HeritagePanel.GAP + HeritagePanel.WIDTH;
		}
		if (owner) {
			rightExtras += HeritagePanel.GAP + artificeW;
		}

		if (open && book.isVisible()) {
			int bookLeft = book.updateScreenPosition(this.width, this.imageWidth);
			boolean fitsBoth = !narrow && bookLeft + this.imageWidth + rightExtras + hudReserve <= this.width;
			if (!fitsBoth) {
				if (heritageJustToggled) {
					book.toggleVisibility();
				} else {
					ClientHeritageHud.setPanelOpen(false);
					open = false;
					rightExtras = owner ? HeritagePanel.GAP + artificeW : 0;
				}
			}
		}

		int left = book.updateScreenPosition(this.width, this.imageWidth);
		boolean heritageOverlay = false;
		int usable = this.width - hudReserve;
		if (rightExtras > 0 && !book.isVisible()) {
			int group = this.imageWidth + rightExtras;
			if (group <= usable) {
				left = (usable - group) / 2;
			} else if (group <= this.width) {
				// Keep the HUD clear by shifting the group left.
				left = Math.max(0, usable - group);
			} else {
				// Doesn't fit even over the HUD: overlay the heritage panel if it is open.
				if (open) {
					heritageOverlay = true;
				} else {
					left = 0;
				}
			}
		}
		this.leftPos = left;

		int heritageX = 0;
		if (open) {
			if (heritageOverlay) {
				int trailing = owner ? HeritagePanel.GAP + artificeW : 0;
				heritageX = Math.max(0, usable - HeritagePanel.WIDTH - trailing);
			} else {
				heritageX = left + this.imageWidth + HeritagePanel.GAP;
			}
		}

		int artificeX = 0;
		boolean artificeOverlay = false;
		if (owner) {
			artificeX = open
				? heritageX + HeritagePanel.WIDTH + HeritagePanel.GAP
				: left + this.imageWidth + HeritagePanel.GAP;
			if (artificeX + artificeW > usable) {
				artificeX = Math.max(0, usable - artificeW);
				int leftBound = open ? heritageX + HeritagePanel.WIDTH : left + this.imageWidth;
				artificeOverlay = artificeX < leftBound;
			}
		}

		hearthAndHeritage$panel.setVisible(open);
		hearthAndHeritage$panel.setOverlay(heritageOverlay);
		hearthAndHeritage$panel.setPosition(heritageX, this.topPos);

		hearthAndHeritage$artificePanel.setVisible(owner);
		hearthAndHeritage$artificePanel.setOverlay(artificeOverlay);
		hearthAndHeritage$artificePanel.setPosition(artificeX, this.topPos);
		hearthAndHeritage$layoutArtificeSlots();

		if (hearthAndHeritage$recipeButton != null) {
			ScreenPosition pos = this.getRecipeBookButtonPosition();
			hearthAndHeritage$recipeButton.setPosition(pos.x(), pos.y());
		}
		hearthAndHeritage$toggle.setPosition(left + HEARTH_AND_HERITAGE$BUTTON_X, this.height / 2 - 22);
		hearthAndHeritage$updateBeaconButtons();
	}

	/** Place the Artifice menu slots over the Artifice panel's slot column. */
	@Unique
	private void hearthAndHeritage$layoutArtificeSlots() {
		if (hearthAndHeritage$artificePanel == null || !hearthAndHeritage$artificePanel.isVisible()) {
			return;
		}
		hearthAndHeritage$artificePanel.layoutSlots(this.menu, this.leftPos, this.topPos);
	}
}

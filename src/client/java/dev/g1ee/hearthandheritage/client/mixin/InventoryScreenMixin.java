package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.ability.AwakeningAbility;
import dev.g1ee.hearthandheritage.client.ability.AwakeningHotbar;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanel;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import dev.g1ee.hearthandheritage.client.gui.HeritageToggleButton;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritageHud;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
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
 * Adds the heritage panel and its toggle button to the survival inventory.
 *
 * <p>Layout, mirroring how vanilla makes room for the recipe book on the left:
 * <ul>
 *   <li>panel closed: vanilla layout, untouched.</li>
 *   <li>panel open, recipe book closed: inventory plus panel (2px gap) centred in the space left of
 *       the awakening hotbar, if that is showing.</li>
 *   <li>recipe book also open: vanilla positions with the panel right of the inventory if it fits;
 *       otherwise opening one closes the other.</li>
 *   <li>screen too narrow: the panel is drawn over the inventory, like vanilla's narrow recipe book.</li>
 * </ul>
 */
@Mixin(InventoryScreen.class)
public abstract class InventoryScreenMixin extends AbstractRecipeBookScreen<InventoryMenu> implements HeritagePanelHost {
	/** Toggle button offset inside the inventory: just right of the recipe book button (at leftPos + 104). */
	@Unique
	private static final int HEARTH_AND_HERITAGE$BUTTON_X = 128;

	@Unique
	private @Nullable HeritagePanel hearthAndHeritage$panel;
	@Unique
	private @Nullable HeritageToggleButton hearthAndHeritage$toggle;
	@Unique
	private @Nullable AbstractWidget hearthAndHeritage$recipeButton;

	private InventoryScreenMixin(InventoryMenu menu, RecipeBookComponent<?> book, Inventory inventory, Component title) {
		super(menu, book, inventory, title);
	}

	@Override
	public @Nullable HeritagePanel hearthAndHeritage$getPanel() {
		return hearthAndHeritage$panel;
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
		hearthAndHeritage$toggle = this.addRenderableWidget(new HeritageToggleButton(0, 0, b -> {
			ClientHeritageHud.setPanelOpen(!ClientHeritageHud.isPanelOpen());
			hearthAndHeritage$relayout(true);
		}));
		hearthAndHeritage$relayout(false);
	}

	/** The panel background, under the slots. */
	@Inject(method = "extractBackground", at = @At("TAIL"))
	private void hearthAndHeritage$panelBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a, CallbackInfo ci) {
		if (hearthAndHeritage$panel != null) {
			hearthAndHeritage$panel.extractBackgroundLayer(graphics);
		}
	}

	@Inject(method = "onRecipeBookButtonClick", at = @At("TAIL"))
	private void hearthAndHeritage$afterRecipeBookToggle(CallbackInfo ci) {
		hearthAndHeritage$relayout(false);
	}

	/**
	 * @param heritageJustToggled true right after the heritage button was pressed; decides whether the
	 *                            panel or the recipe book gives way when there is no room for both
	 */
	@Unique
	private void hearthAndHeritage$relayout(boolean heritageJustToggled) {
		if (hearthAndHeritage$panel == null || hearthAndHeritage$toggle == null) {
			return;
		}
		AbstractRecipeBookScreenAccessor self = (AbstractRecipeBookScreenAccessor) this;
		RecipeBookComponent<?> book = self.hearthAndHeritage$getRecipeBookComponent();
		boolean narrow = self.hearthAndHeritage$isWidthTooNarrow();
		boolean open = ClientHeritageHud.isPanelOpen();
		AwakeningAbility awakening = ClientAbilities.awakening();
		// Keep the awakening hotbar's 22px on the right clear while it is showing.
		int hudReserve = awakening != null ? AwakeningHotbar.BAR_THICKNESS : 0;
		int extra = HeritagePanel.GAP + HeritagePanel.WIDTH;

		if (open && book.isVisible()) {
			int bookLeft = book.updateScreenPosition(this.width, this.imageWidth);
			boolean fitsBoth = !narrow && bookLeft + this.imageWidth + extra + hudReserve <= this.width;
			if (!fitsBoth) {
				if (heritageJustToggled) {
					book.toggleVisibility();
				} else {
					ClientHeritageHud.setPanelOpen(false);
					open = false;
				}
			}
		}

		int left = book.updateScreenPosition(this.width, this.imageWidth);
		boolean overlay = false;
		int usable = this.width - hudReserve;
		if (open && !book.isVisible()) {
			int group = this.imageWidth + extra;
			if (group <= usable) {
				left = (usable - group) / 2;
			} else if (group <= this.width) {
				left = Math.max(0, usable - group);
			} else {
				overlay = true;
			}
		}
		this.leftPos = left;

		int panelX = overlay ? Math.max(0, usable - HeritagePanel.WIDTH) : left + this.imageWidth + HeritagePanel.GAP;
		hearthAndHeritage$panel.setVisible(open);
		hearthAndHeritage$panel.setOverlay(overlay);
		hearthAndHeritage$panel.setPosition(panelX, this.topPos);

		if (hearthAndHeritage$recipeButton != null) {
			ScreenPosition pos = this.getRecipeBookButtonPosition();
			hearthAndHeritage$recipeButton.setPosition(pos.x(), pos.y());
		}
		hearthAndHeritage$toggle.setPosition(left + HEARTH_AND_HERITAGE$BUTTON_X, this.height / 2 - 22);
	}
}

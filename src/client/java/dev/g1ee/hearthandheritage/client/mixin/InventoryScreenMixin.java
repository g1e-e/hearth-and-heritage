package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.ability.AwakeningAbility;
import dev.g1ee.hearthandheritage.client.ability.AwakeningHotbar;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.gui.ArtifactSlots;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanel;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import dev.g1ee.hearthandheritage.client.gui.HeritageTabButton;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritageHud;
import dev.g1ee.hearthandheritage.client.kindling.ClientKindling;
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
 * Adds the heritage panel to the survival inventory, opened and closed with a small tab button on the
 * right edge of the inventory (or of the panel while it is open) showing {@code >} or {@code <}.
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
	@Unique
	private static final Component HEARTH_AND_HERITAGE$OPEN = Component.literal(">");
	@Unique
	private static final Component HEARTH_AND_HERITAGE$CLOSE = Component.literal("<");

	@Unique
	private @Nullable HeritagePanel hearthAndHeritage$panel;
	@Unique
	private @Nullable Button hearthAndHeritage$toggle;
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
		ClientKindling.cancelRevert();
		this.addWidget(hearthAndHeritage$panel);
		hearthAndHeritage$toggle = this.addRenderableWidget(new HeritageTabButton(HEARTH_AND_HERITAGE$OPEN, b -> {
			ClientKindling.cancelRevert();
			ClientHeritageHud.setPanelOpen(!ClientHeritageHud.isPanelOpen());
			hearthAndHeritage$relayout(true);
		}));
		hearthAndHeritage$relayout(false);
	}

	/** The panel background and the artifact slots' wells, under the items. */
	@Inject(method = "extractBackground", at = @At("TAIL"))
	private void hearthAndHeritage$panelBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a, CallbackInfo ci) {
		ArtifactSlots.drawWells(graphics, this.menu, this.leftPos, this.topPos);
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
		ArtifactSlots.layout(this.menu);
		AbstractRecipeBookScreenAccessor self = (AbstractRecipeBookScreenAccessor) this;
		RecipeBookComponent<?> book = self.hearthAndHeritage$getRecipeBookComponent();
		boolean narrow = self.hearthAndHeritage$isWidthTooNarrow();
		boolean open = ClientHeritageHud.isPanelOpen();
		AwakeningAbility awakening = ClientAbilities.awakening();
		// Keep the awakening hotbar's 22px on the right clear while it is showing.
		int hudReserve = awakening != null ? AwakeningHotbar.BAR_THICKNESS : 0;
		int extra = HeritagePanel.GAP + HeritagePanel.WIDTH;
		int tab = HeritagePanel.GAP + HeritagePanel.TAB_WIDTH;

		if (open && book.isVisible()) {
			int bookLeft = book.updateScreenPosition(this.width, this.imageWidth);
			boolean fitsBoth = !narrow && bookLeft + this.imageWidth + extra + tab + hudReserve <= this.width;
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
			int group = this.imageWidth + extra + tab;
			if (group <= usable) {
				left = (usable - group) / 2;
			} else if (group <= this.width) {
				left = Math.max(0, usable - group);
			} else {
				overlay = true;
			}
		}
		this.leftPos = left;

		int panelX = overlay ? Math.max(0, usable - tab - HeritagePanel.WIDTH) : left + this.imageWidth + HeritagePanel.GAP;
		hearthAndHeritage$panel.setVisible(open);
		hearthAndHeritage$panel.setOverlay(overlay);
		hearthAndHeritage$panel.setPosition(panelX, this.topPos);

		if (hearthAndHeritage$recipeButton != null) {
			ScreenPosition pos = this.getRecipeBookButtonPosition();
			hearthAndHeritage$recipeButton.setPosition(pos.x(), pos.y());
			hearthAndHeritage$recipeButton.visible = !overlay; // it would be under the panel and still take clicks
		}
		// The tab sits on the right edge of whatever is rightmost: the panel when open, else the inventory.
		int tabX = (open ? panelX + HeritagePanel.WIDTH : left + this.imageWidth) + HeritagePanel.GAP;
		hearthAndHeritage$toggle.setPosition(Math.min(tabX, this.width - HeritagePanel.TAB_WIDTH), this.topPos + (this.imageHeight - HeritagePanel.TAB_HEIGHT) / 2);
		hearthAndHeritage$toggle.setMessage(open ? HEARTH_AND_HERITAGE$CLOSE : HEARTH_AND_HERITAGE$OPEN);
	}
}

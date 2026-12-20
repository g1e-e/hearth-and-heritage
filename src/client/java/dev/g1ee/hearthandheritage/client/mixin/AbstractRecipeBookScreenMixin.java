package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.client.gui.ArtificePanel;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanel;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractRecipeBookScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractRecipeBookScreen.class)
public abstract class AbstractRecipeBookScreenMixin {
	/** Draw the heritage panel in the same layer as the recipe book (above the inventory, below the carried item). */
	@Inject(method = "extractRenderState", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/screens/recipebook/RecipeBookComponent;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V",
		shift = At.Shift.AFTER))
	private void hearthAndHeritage$renderPanel(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a, CallbackInfo ci) {
		if ((Object) this instanceof HeritagePanelHost host) {
			HeritagePanel panel = host.hearthAndHeritage$getPanel();
			if (panel != null) {
				panel.extractRenderState(graphics, mouseX, mouseY, a);
			}
		}
	}

	/** Clicking the heritage or Artifice panel is not "outside the inventory", so a carried item is not dropped. */
	@Inject(method = "hasClickedOutside", at = @At("RETURN"), cancellable = true)
	private void hearthAndHeritage$panelIsInside(double mx, double my, int xo, int yo, CallbackInfoReturnable<Boolean> cir) {
		if (!cir.getReturnValueZ() || !((Object) this instanceof HeritagePanelHost host)) {
			return;
		}
		HeritagePanel panel = host.hearthAndHeritage$getPanel();
		if (panel != null && panel.containsPoint(mx, my)) {
			cir.setReturnValue(false);
			return;
		}
		ArtificePanel artifice = host.hearthAndHeritage$getArtificePanel();
		if (artifice != null && artifice.containsPoint(mx, my)) {
			cir.setReturnValue(false);
		}
	}
}

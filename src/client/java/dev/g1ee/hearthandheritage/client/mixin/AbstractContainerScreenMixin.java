package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.client.gui.HeritagePanel;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** While the heritage panel covers the inventory, only its own slots are under the mouse there. */
@Mixin(AbstractContainerScreen.class)
abstract class AbstractContainerScreenMixin {
	@Inject(method = "getHoveredSlot", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$slotOnCoveringPanel(double x, double y, CallbackInfoReturnable<Slot> cir) {
		if ((Object) this instanceof HeritagePanelHost host) {
			HeritagePanel panel = host.hearthAndHeritage$getPanel();
			if (panel != null && panel.isOverlay() && panel.containsPoint(x, y)) {
				cir.setReturnValue(panel.artifactSlotAt(x, y));
			}
		}
	}
}

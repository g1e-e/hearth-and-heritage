package dev.g1ee.hearthandheritage.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.g1ee.hearthandheritage.client.gui.HeritagePanelHost;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.EffectsInInventory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Vanilla draws status effects just right of the inventory; move them past the heritage panel when it is open. */
@Mixin(EffectsInInventory.class)
public abstract class EffectsInInventoryMixin {
	@Shadow
	@Final
	private AbstractContainerScreen<?> screen;

	@ModifyExpressionValue(method = {"canSeeEffects", "extractRenderState"}, at = @At(value = "FIELD",
		target = "Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;leftPos:I"))
	private int hearthAndHeritage$shiftPastPanel(int leftPos) {
		return screen instanceof HeritagePanelHost host ? leftPos + host.hearthAndHeritage$effectsShift() : leftPos;
	}
}

package dev.g1ee.hearthandheritage.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeSlot;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Drag-spread preview: an Artifice slot fills up to its own (big) limit, matching the server-side
 * drag in AbstractContainerMenuMixin, so the preview count and the remainder are right.
 */
@Mixin(AbstractContainerScreen.class)
abstract class AbstractContainerScreenMixin {
	@WrapOperation(method = {"extractSlot", "recalculateQuickCraftRemaining"}, at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I", ordinal = 0))
	private int hh$dragArtificeLimit(int itemMax, int slotMax, Operation<Integer> original, @Local Slot slot) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		int min = original.call(itemMax, slotMax);
		return slot instanceof ArtificeSlot ? slotMax : min;
	}
}

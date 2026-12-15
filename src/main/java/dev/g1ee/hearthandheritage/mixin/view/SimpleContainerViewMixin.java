package dev.g1ee.hearthandheritage.mixin.view;

import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeView;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A read-only Artifice view never enters a simple container (mob inventories, many mod containers). */
@Mixin(SimpleContainer.class)
abstract class SimpleContainerViewMixin {
	@ModifyVariable(method = "setItem", at = @At("HEAD"), argsOnly = true)
	private ItemStack hh$noViewSet(ItemStack stack) {
		return ArtificeView.materialize(stack);
	}

	@Inject(method = "addItem", at = @At("HEAD"), cancellable = true)
	private void hh$noViewAdd(ItemStack stack, CallbackInfoReturnable<ItemStack> cir) {
		if (ArtificeView.isView(stack)) {
			cir.setReturnValue(ItemStack.EMPTY);
		}
	}
}

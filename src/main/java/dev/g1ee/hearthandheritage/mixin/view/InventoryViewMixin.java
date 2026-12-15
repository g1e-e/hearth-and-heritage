package dev.g1ee.hearthandheritage.mixin.view;

import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeView;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A read-only Artifice view never enters a player inventory. */
@Mixin(Inventory.class)
abstract class InventoryViewMixin {
	@Inject(method = {"add(Lnet/minecraft/world/item/ItemStack;)Z", "add(ILnet/minecraft/world/item/ItemStack;)Z"}, at = @At("HEAD"), cancellable = true)
	private void hh$noViewAdd(CallbackInfoReturnable<Boolean> cir, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) ItemStack stack) {
		if (ArtificeView.isView(stack)) {
			cir.setReturnValue(false);
		}
	}

	@ModifyVariable(method = "setItem", at = @At("HEAD"), argsOnly = true)
	private ItemStack hh$noViewSet(ItemStack stack) {
		return ArtificeView.materialize(stack);
	}

	@ModifyVariable(method = "placeItemBackInInventory(Lnet/minecraft/world/item/ItemStack;Z)V", at = @At("HEAD"), argsOnly = true)
	private ItemStack hh$noViewPlace(ItemStack stack) {
		return ArtificeView.materialize(stack);
	}
}

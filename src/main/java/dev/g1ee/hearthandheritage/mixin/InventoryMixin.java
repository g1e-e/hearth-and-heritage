package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A thrown in-use Artifice trident is consumed from its Artifice slot, not searched for in the inventory. */
@Mixin(Inventory.class)
abstract class InventoryMixin {
	@Shadow
	@Final
	public Player player;

	@Inject(method = "removeItem(Lnet/minecraft/world/item/ItemStack;)V", at = @At("HEAD"), cancellable = true)
	private void hh$removeInUse(ItemStack stack, CallbackInfo ci) {
		if (Artifice.removeInUse(this.player, stack)) {
			ci.cancel();
		}
	}
}

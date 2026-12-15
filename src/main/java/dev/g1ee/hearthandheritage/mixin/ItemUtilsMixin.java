package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * An Artifice stack "used up into" its own remainder (an Artifice water bucket emptied into a
 * bucket): the vanilla item pays and no remainder is handed out, because the Artifice item stays.
 * Real products (a filled bucket, a water bottle, a filled map) are still given as usual.
 */
@Mixin(ItemUtils.class)
abstract class ItemUtilsMixin {
	@Inject(method = "createFilledResult(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;", at = @At("HEAD"), cancellable = true)
	private static void hh$artificeRemainder(ItemStack stack, Player player, ItemStack filled, boolean limitCreativeStackSize, CallbackInfoReturnable<ItemStack> cir) {
		ItemStack keep = Artifice.filledResult(stack, player, filled);
		if (keep != null) {
			cir.setReturnValue(keep);
		}
	}
}

package dev.g1ee.hearthandheritage.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.g1ee.hearthandheritage.ember.FuelEating;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.item.ItemUseAnimation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Fuel an Ember eats is held to the mouth like food. */
@Mixin(ItemInHandRenderer.class)
abstract class ItemInHandRendererMixin {
	@ModifyExpressionValue(method = "renderArmWithItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;getUseAnimation()Lnet/minecraft/world/item/ItemUseAnimation;"))
	private ItemUseAnimation hearthAndHeritage$eatFuel(ItemUseAnimation animation, @Local(argsOnly = true) AbstractClientPlayer player) {
		return FuelEating.isEating(player) ? ItemUseAnimation.EAT : animation;
	}
}

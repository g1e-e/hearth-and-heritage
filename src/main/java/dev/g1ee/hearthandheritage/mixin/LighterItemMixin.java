package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.g1ee.hearthandheritage.ember.FireLighting;
import net.minecraft.world.item.FireChargeItem;
import net.minecraft.world.item.FlintAndSteelItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** An Ember's flame uses these on blocks to light them, without setting fire to everything it touches. */
@Mixin({FlintAndSteelItem.class, FireChargeItem.class})
abstract class LighterItemMixin {
	@ModifyExpressionValue(method = "useOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/BaseFireBlock;canBePlacedAt(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"))
	private boolean hearthAndHeritage$noLooseFire(boolean canPlace) {
		return canPlace && !FireLighting.isOnlyLighting();
	}
}

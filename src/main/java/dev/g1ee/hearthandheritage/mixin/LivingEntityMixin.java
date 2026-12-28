package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.g1ee.hearthandheritage.ember.FuelEating;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
	@Inject(method = "stopUsingItem", at = @At("TAIL"))
	private void hearthAndHeritage$stopEatingFuel(CallbackInfo ci) {
		FuelEating.onStopUsing((LivingEntity) (Object) this);
	}

	/** A crossbow is finished by letting go, but not when an Ember eats it. */
	@ModifyExpressionValue(method = {"updateUsingItem", "releaseUsingItem"},
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;useOnRelease()Z"))
	private boolean hearthAndHeritage$eatCrossbow(boolean onRelease) {
		return onRelease && !FuelEating.isEating((LivingEntity) (Object) this);
	}
}

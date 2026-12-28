package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.g1ee.hearthandheritage.ember.FuelEating;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Makes fuel edible for an Ember, on both sides. See {@link FuelEating}. */
@Mixin(ItemStack.class)
abstract class ItemStackMixin {
	@Inject(method = "use", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$eatInstead(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
		if (FuelEating.eatsInsteadOfUsing(player, (ItemStack) (Object) this) && FuelEating.start(player, hand)) {
			cir.setReturnValue(InteractionResult.CONSUME);
		}
	}

	/** The item had no use for this click. */
	@ModifyReturnValue(method = "use", at = @At("RETURN"))
	private InteractionResult hearthAndHeritage$eatFuel(InteractionResult result, Level level, Player player, InteractionHand hand) {
		if (!result.consumesAction() && FuelEating.canEat(player, player.getItemInHand(hand)) && FuelEating.start(player, hand)) {
			return InteractionResult.CONSUME;
		}
		return result;
	}

	@ModifyReturnValue(method = "getUseDuration", at = @At("RETURN"))
	private int hearthAndHeritage$eatingTime(int duration, LivingEntity user) {
		return FuelEating.isEating(user) ? FuelEating.duration() : duration;
	}

	@Inject(method = "onUseTick", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$chewFuel(Level level, LivingEntity entity, int ticksRemaining, CallbackInfo ci) {
		if (FuelEating.isEating(entity)) {
			FuelEating.tick(entity, (ItemStack) (Object) this, ticksRemaining);
			ci.cancel();
		}
	}

	@Inject(method = "finishUsingItem", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$swallowFuel(Level level, LivingEntity entity, CallbackInfoReturnable<ItemStack> cir) {
		if (FuelEating.isEating(entity)) {
			cir.setReturnValue(FuelEating.finish(level, entity, (ItemStack) (Object) this));
		}
	}

	/** Letting go early only stops eating. */
	@Inject(method = "releaseUsing", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$stopEatingFuel(Level level, LivingEntity entity, int ticksRemaining, CallbackInfo ci) {
		if (FuelEating.isEating(entity)) {
			ci.cancel();
		}
	}
}

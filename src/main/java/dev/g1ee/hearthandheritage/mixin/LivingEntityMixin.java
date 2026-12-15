package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeServer;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeUseHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** Getter scope, weapon copy, item-use lifecycle and attribute hooks. See {@link Artifice}. */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin implements ArtificeUseHolder {
	@org.spongepowered.asm.mixin.Unique
	private Object hh$artificeUse;

	@Override
	public Object hh$artificeUse() {
		return this.hh$artificeUse;
	}

	@Override
	public void hh$setArtificeUse(Object key, Object use) {
		if (Artifice.isUseKey(key)) {
			this.hh$artificeUse = use;
		}
	}

	@Shadow
	protected ItemStack useItem;

	@ModifyReturnValue(method = "getItemBySlot", at = @At("RETURN"))
	private ItemStack hh$mainHandRead(ItemStack original, @Local(argsOnly = true) EquipmentSlot slot) {
		return slot == EquipmentSlot.MAINHAND ? Artifice.scopedMainHand((LivingEntity) (Object) this, original) : original;
	}

	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "setItemSlot", at = @At("HEAD"), argsOnly = true)
	private ItemStack hh$noView(ItemStack stack) {
		return dev.g1ee.hearthandheritage.heritage.artifice.ArtificeView.materialize(stack);
	}

	@Inject(method = "setItemSlot", at = @At("HEAD"), cancellable = true)
	private void hh$mainHandWrite(EquipmentSlot slot, ItemStack stack, CallbackInfo ci) {
		if (slot == EquipmentSlot.MAINHAND && Artifice.scopedMainHandWrite((LivingEntity) (Object) this, stack)) {
			ci.cancel();
		}
	}

	@ModifyReturnValue(method = "getWeaponItem", at = @At("RETURN"))
	private ItemStack hh$weapon(ItemStack original) {
		ItemStack artifice = Artifice.dynamicWeapon((LivingEntity) (Object) this);
		return artifice != null ? artifice : original;
	}

	@Inject(method = "startUsingItem", at = @At("TAIL"))
	private void hh$startUsing(InteractionHand hand, CallbackInfo ci) {
		Artifice.onStartUsing((LivingEntity) (Object) this, hand, this.useItem);
	}

	@WrapOperation(
			method = {"updatingUsingItem", "completeUsingItem", "releaseUsingItem"},
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;")
	)
	private ItemStack hh$useHand(LivingEntity self, InteractionHand hand, Operation<ItemStack> original) {
		// The real hand for a non-Artifice use; Artifice.useHand swaps in the in-use Artifice stack.
		ItemStack real;
		Artifice.enterVisual();
		try {
			real = original.call(self, hand);
		} finally {
			Artifice.exitVisual();
		}
		return Artifice.useHand(self, hand, real);
	}

	/** Equipment change detection (attributes, enchantment location effects, equipment packets to others) uses the real hand. */
	@WrapMethod(method = "collectEquipmentChanges")
	private @Nullable Map<EquipmentSlot, ItemStack> hh$visualEquipment(Operation<Map<EquipmentSlot, ItemStack>> original) {
		// 26.1.2: collectEquipmentChanges() takes no arguments (it reads this.lastEquipmentItems itself).
		Artifice.enterVisual();
		try {
			return original.call();
		} finally {
			Artifice.exitVisual();
		}
	}

	@WrapOperation(
			method = "completeUsingItem",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;setItemInHand(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)V")
	)
	private void hh$useResult(LivingEntity self, InteractionHand hand, ItemStack result, Operation<Void> original) {
		if (!Artifice.captureUseResult(self, hand, result)) {
			original.call(self, hand, result);
		}
	}

	@Inject(method = "stopUsingItem", at = @At("HEAD"))
	private void hh$stopUsing(CallbackInfo ci) {
		Artifice.onStopUsing((LivingEntity) (Object) this);
	}

	@ModifyReturnValue(method = "getUseItem", at = @At("RETURN"))
	private ItemStack hh$useItemView(ItemStack original) {
		return Artifice.useItemView((LivingEntity) (Object) this, original);
	}

	@Inject(method = "detectEquipmentUpdates", at = @At("TAIL"))
	private void hh$afterEquipment(CallbackInfo ci) {
		Artifice.afterEquipmentUpdates((LivingEntity) (Object) this);
	}

	// --- death protection (totem) ---------------------------------------------------------------

	/** An Artifice totem is paid for by the vanilla hotbar item, and does nothing without one. */
	@WrapOperation(method = "checkTotemDeathProtection", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$totemHand(LivingEntity self, InteractionHand hand, Operation<ItemStack> original) {
		ItemStack read = original.call(self, hand);
		if (hand != InteractionHand.MAIN_HAND) {
			return read;
		}
		ItemStack paid = Artifice.deathProtectionHand(self, read);
		return paid != null ? paid : read;
	}

	/**
	 * Recovery compass death save: the fatal-damage death check in hurtServer, before totems (what
	 * Fabric's ALLOW_DEATH event wrapped). False = still alive, so no totem and no death.
	 */
	@WrapOperation(method = "hurtServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isDeadOrDying()Z", ordinal = 1))
	private boolean hh$allowDeath(LivingEntity self, Operation<Boolean> original, ServerLevel level, DamageSource source, float damage) {
		return original.call(self) && ArtificeServer.allowDeath(self, source, damage);
	}
}

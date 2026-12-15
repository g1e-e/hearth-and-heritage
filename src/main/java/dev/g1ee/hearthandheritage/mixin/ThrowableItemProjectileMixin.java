package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Any item projectile (snowball, egg, pearl, splash potion, a modded throwable) thrown from an
 * Artifice item: the synced item (what clients render, hit particles) is the vanilla hotbar item
 * that paid for it, while server-side behaviour ({@code getItem()}: potion contents, egg variant,
 * modded effects) keeps coming from the Artifice item.
 */
@Mixin(ThrowableItemProjectile.class)
abstract class ThrowableItemProjectileMixin {
	@Shadow
	@Final
	private static EntityDataAccessor<ItemStack> DATA_ITEM_STACK;

	@Unique
	private static final String HH$DISPLAY_KEY = "hearth_and_heritage:display_item";

	@Unique
	private @Nullable ItemStack hh$behavior;

	@Inject(method = "setItem", at = @At("HEAD"), cancellable = true)
	private void hh$splitDisplay(ItemStack source, CallbackInfo ci) {
		ItemStack display = Artifice.thrownDisplay(source);
		if (display == null) {
			this.hh$behavior = null;
			return;
		}
		this.hh$behavior = source.copyWithCount(1);
		((ThrowableItemProjectile) (Object) this).getEntityData().set(DATA_ITEM_STACK, display);
		ci.cancel();
	}

	@Inject(method = "getItem", at = @At("HEAD"), cancellable = true)
	private void hh$behaviorItem(CallbackInfoReturnable<ItemStack> cir) {
		if (this.hh$behavior != null) {
			cir.setReturnValue(this.hh$behavior);
		}
	}

	@Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
	private void hh$saveDisplay(ValueOutput output, CallbackInfo ci) {
		if (this.hh$behavior != null) {
			output.store(HH$DISPLAY_KEY, ItemStack.CODEC, ((ThrowableItemProjectile) (Object) this).getEntityData().get(DATA_ITEM_STACK));
		}
	}

	@Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
	private void hh$loadDisplay(ValueInput input, CallbackInfo ci) {
		input.read(HH$DISPLAY_KEY, ItemStack.CODEC).ifPresent(display -> {
			ThrowableItemProjectile self = (ThrowableItemProjectile) (Object) this;
			this.hh$behavior = self.getEntityData().get(DATA_ITEM_STACK).copy();
			self.getEntityData().set(DATA_ITEM_STACK, display);
		});
	}
}

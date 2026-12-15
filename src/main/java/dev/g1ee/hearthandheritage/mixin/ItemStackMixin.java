package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeStackFlag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The one shared consumption point: every count change (shrink, grow, consume, split,
 * copyAndClear, limitSize) goes through {@code setCount}, and every durability change through
 * {@code setDamageValue}. On a stack an Artifice action is using, a lower count is paid by the
 * owner's selected vanilla hotbar item instead and durability loss is a no-op. Works the same
 * for vanilla and modded items because no item code is involved.
 */
@Mixin(ItemStack.class)
abstract class ItemStackMixin implements ArtificeStackFlag {
	@Shadow
	private int count;

	@Unique
	private @Nullable Player hh$owner;

	@Override
	public @Nullable Player hh$artificeOwner() {
		return this.hh$owner;
	}

	@Override
	public void hh$setArtificeOwner(Object key, @Nullable Player owner) {
		if (Artifice.isUseKey(key)) {
			this.hh$owner = owner;
		}
	}

	@Inject(method = "setCount", at = @At("HEAD"), cancellable = true)
	private void hh$payWithVanilla(int newCount, CallbackInfo ci) {
		if (this.hh$owner != null && Artifice.redirectCount((ItemStack) (Object) this, this.hh$owner, this.count, newCount)) {
			ci.cancel();
		}
	}

	@Inject(method = "setDamageValue", at = @At("HEAD"), cancellable = true)
	private void hh$noWear(int value, CallbackInfo ci) {
		if (this.hh$owner != null && Artifice.blocksWear((ItemStack) (Object) this, value)) {
			ci.cancel();
		}
	}
}

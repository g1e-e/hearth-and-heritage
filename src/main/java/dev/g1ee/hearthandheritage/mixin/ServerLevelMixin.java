package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A projectile from an Artifice action that could not pay with the vanilla item is never spawned. */
@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
	@Inject(method = "addFreshEntity", at = @At("HEAD"), cancellable = true)
	private void hh$unpaidProjectile(Entity entity, CallbackInfoReturnable<Boolean> cir) {
		if (Artifice.vetoUnpaidProjectile(entity)) {
			entity.discard();
			cir.setReturnValue(false);
		}
	}
}

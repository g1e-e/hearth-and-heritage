package dev.g1ee.hearthandheritage.mixin.sable;

import dev.g1ee.hearthandheritage.compat.SableSupport;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Propellers, balloons and the like do not push a frozen structure. */
@Mixin(value = ServerSubLevel.class, remap = false)
abstract class ServerSubLevelMixin {
	@Inject(method = {"prePhysicsTick", "applyQueuedForces"}, at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$standStill(CallbackInfo ci) {
		if (SableSupport.isFrozen((SubLevel) (Object) this)) {
			ci.cancel();
		}
	}
}

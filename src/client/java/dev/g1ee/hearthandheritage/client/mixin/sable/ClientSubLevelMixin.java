package dev.g1ee.hearthandheritage.client.mixin.sable;

import dev.g1ee.hearthandheritage.compat.SableSupport;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientSubLevel.class, remap = false)
abstract class ClientSubLevelMixin {
	/** The client follows the server a little behind, so it would drift on for a moment. */
	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$standStill(CallbackInfo ci) {
		ClientSubLevel structure = (ClientSubLevel) (Object) this;
		if (SableSupport.isFrozen(structure)) {
			structure.updateLastPose();
			ci.cancel();
		}
	}
}

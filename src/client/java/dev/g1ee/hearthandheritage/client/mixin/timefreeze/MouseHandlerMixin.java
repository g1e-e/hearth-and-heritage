package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import dev.g1ee.hearthandheritage.client.timefreeze.ClientFreeze;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
	/** Frozen by another player: not even the eyes move. */
	@Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$frozenGaze(double time, CallbackInfo ci) {
		if (ClientFreeze.isSelfFrozen()) {
			ci.cancel();
		}
	}
}

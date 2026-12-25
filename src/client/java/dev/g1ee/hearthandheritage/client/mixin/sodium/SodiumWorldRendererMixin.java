package dev.g1ee.hearthandheritage.client.mixin.sodium;

import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Blocks that have moved already are still seen in their old places until they fly off. */
@Mixin(SodiumWorldRenderer.class)
abstract class SodiumWorldRendererMixin {
	@Inject(method = "scheduleRebuildForChunk", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$holdTerrain(int x, int y, int z, boolean important, CallbackInfo ci) {
		if (ClientFlight.holds(x, y, z)) {
			ci.cancel();
		}
	}
}

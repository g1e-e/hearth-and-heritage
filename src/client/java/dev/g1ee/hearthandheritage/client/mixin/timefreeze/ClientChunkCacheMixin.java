package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The terrain around shows the shadows of what a swap moves once it has landed. */
@Mixin(ClientChunkCache.class)
abstract class ClientChunkCacheMixin {
	@Inject(method = "onLightUpdate", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$lightLater(LightLayer layer, SectionPos pos, CallbackInfo ci) {
		if (ClientFlight.lightLater(pos)) {
			ci.cancel();
		}
	}
}

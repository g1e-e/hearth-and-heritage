package dev.g1ee.hearthandheritage.heritage.artifice.mixin;

import dev.g1ee.hhtest.compass.OverlayCapture;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** GameTest-only: records action-bar / overlay text so tests can assert the compass no longer sends any. */
@Mixin(ServerPlayer.class)
abstract class OverlayMessageCaptureMixin {
	@Inject(method = "sendOverlayMessage", at = @At("HEAD"))
	private void hhtest$captureOverlay(Component message, CallbackInfo ci) {
		OverlayCapture.record(message);
	}

	@Inject(method = "sendSystemMessage(Lnet/minecraft/network/chat/Component;Z)V", at = @At("HEAD"))
	private void hhtest$captureSystemOverlay(Component message, boolean overlay, CallbackInfo ci) {
		if (overlay) {
			OverlayCapture.record(message);
		}
	}
}

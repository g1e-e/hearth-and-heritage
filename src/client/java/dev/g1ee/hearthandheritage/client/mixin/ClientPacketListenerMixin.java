package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.client.worldheart.StretchSteps;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What a sign, banner or the like shows has to wait together with its block. */
@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
	@Inject(method = "handleBlockEntityData", cancellable = true,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ClientboundBlockEntityDataPacket;getPos()Lnet/minecraft/core/BlockPos;"))
	private void hearth_and_heritage$waitForItsStep(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
		if (StretchSteps.holdBack(packet)) {
			ci.cancel();
		}
	}
}

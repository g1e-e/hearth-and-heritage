package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.client.worldheart.FlyingBlocks;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What a flying sign, banner or the like shows arrives before the block does, so it has to wait too. */
@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
	@Inject(method = "handleBlockEntityData", cancellable = true,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ClientboundBlockEntityDataPacket;getPos()Lnet/minecraft/core/BlockPos;"))
	private void hearth_and_heritage$waitForFlyingBlock(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
		if (FlyingBlocks.holdBack(packet)) {
			ci.cancel();
		}
	}
}

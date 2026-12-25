package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.client.worldheart.FlyingBlocks;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A block the World Heart is moving only shows up in its new place once it has flown there. */
@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
	@Inject(method = "setServerVerifiedBlockState", at = @At("HEAD"), cancellable = true)
	private void hearth_and_heritage$waitForFlyingBlock(BlockPos pos, BlockState state, int flags, CallbackInfo ci) {
		if (FlyingBlocks.holdBack(pos, state)) {
			ci.cancel();
		}
	}
}

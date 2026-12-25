package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.client.worldheart.StretchSteps;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Blocks of a fast World Heart stretch show up one after the other. */
@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
	@Inject(method = "setServerVerifiedBlockState", at = @At("HEAD"), cancellable = true)
	private void hearth_and_heritage$waitForItsStep(BlockPos pos, BlockState state, int flags, CallbackInfo ci) {
		if (StretchSteps.holdBack(pos, state)) {
			ci.cancel();
		}
	}
}

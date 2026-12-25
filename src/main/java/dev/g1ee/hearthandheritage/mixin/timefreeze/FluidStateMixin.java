package dev.g1ee.hearthandheritage.mixin.timefreeze;

import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FluidState.class)
abstract class FluidStateMixin {
	@Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$frozenLava(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
		if (TimeFreeze.isFrozen(level, pos)) {
			ci.cancel();
		}
	}
}

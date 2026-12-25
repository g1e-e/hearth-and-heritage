package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.g1ee.hearthandheritage.client.timefreeze.ClientFreeze;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** No crackling, dripping or bubbling. The particles alone would be stopped anyway, but not their sounds. */
@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
	@WrapWithCondition(method = "doAnimateTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;animateTick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"))
	private boolean hearthAndHeritage$frozenBlock(Block block, BlockState state, Level level, BlockPos pos, RandomSource random) {
		return !TimeFreeze.isFrozen(level, pos);
	}

	@WrapWithCondition(method = "doAnimateTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FluidState;animateTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"))
	private boolean hearthAndHeritage$frozenFluid(FluidState state, Level level, BlockPos pos, RandomSource random) {
		return !TimeFreeze.isFrozen(level, pos);
	}

	/** Arrows and the like stop where the box begins. */
	@Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$stopAtEdge(Entity entity, CallbackInfo ci) {
		ClientFreeze.correctNow(entity);
		if (TimeFreeze.stopAtEdge(entity)) {
			ci.cancel();
		}
	}
}

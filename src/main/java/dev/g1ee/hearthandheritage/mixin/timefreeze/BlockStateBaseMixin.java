package dev.g1ee.hearthandheritage.mixin.timefreeze;

import dev.g1ee.hearthandheritage.timefreeze.HeldTime;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.redstone.Orientation;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateBaseMixin {
	@Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$frozenGrowth(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
		if (TimeFreeze.isFrozen(level, pos)) {
			ci.cancel();
		}
	}

	@Inject(method = "handleNeighborChanged", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$frozenRedstone(Level level, BlockPos pos, Block block, @Nullable Orientation orientation, boolean movedByPiston, CallbackInfo ci) {
		if (level instanceof ServerLevel server && TimeFreeze.isFrozen(level, pos)) {
			HeldTime.postpone(server, pos, block);
			ci.cancel();
		}
	}

	/** Pressure plates, tripwire, portals. */
	@Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$frozenTouch(Level level, BlockPos pos, Entity entity, InsideBlockEffectApplier effects, boolean precise, CallbackInfo ci) {
		if (TimeFreeze.isFrozen(level, pos)) {
			ci.cancel();
		}
	}
}

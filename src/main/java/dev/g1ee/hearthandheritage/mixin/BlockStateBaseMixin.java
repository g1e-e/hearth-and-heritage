package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Multiblock integrity around temporary line/pillar blocks: a temporary block never changes a
 * neighbour's shape (the surviving part of a door, bed, tall plant or piston keeps its state), and an
 * upper half survives while its lower half is temporarily replaced.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateBaseMixin {
	@Shadow
	protected abstract BlockState asState();

	@Inject(method = "updateShape", at = @At("HEAD"), cancellable = true)
	private void hh$keepShapeNextToTemporary(LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction direction,
			BlockPos neighbourPos, BlockState neighbourState, RandomSource random, CallbackInfoReturnable<BlockState> cir) {
		if (ArtificeServer.suppressShapeUpdate(level, neighbourPos)) {
			cir.setReturnValue(this.asState());
		}
	}

	@Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true)
	private void hh$surviveOverTemporary(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (ArtificeServer.keepsSurviving(this.asState(), level, pos)) {
			cir.setReturnValue(true);
		}
	}
}

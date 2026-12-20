package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeServer;
import dev.g1ee.hearthandheritage.heritage.artifice.BeaconServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.redstone.Orientation;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Multiblock integrity around temporary line blocks: a temporary block never changes a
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

	/** Beacon line blocks: a scheduled tick that removed the block puts it back. */
	@Inject(method = "tick", at = @At("RETURN"))
	private void hh$lineBlockAfterTick(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
		BeaconServer.afterLineBlockUpdate(level, pos, this.asState());
	}

	/** Beacon line blocks: a neighbour change that removed the block puts it back. */
	@Inject(method = "handleNeighborChanged", at = @At("RETURN"))
	private void hh$lineBlockAfterNeighbour(Level level, BlockPos pos, Block neighbourBlock, @Nullable Orientation orientation,
			boolean movedByPiston, CallbackInfo ci) {
		BeaconServer.afterLineBlockUpdate(level, pos, this.asState());
	}

	/** Beacon line blocks stay even without support. */
	@Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true)
	private void hh$lineBlockSurvives(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (BeaconServer.keepsLineBlock(level, pos)) {
			cir.setReturnValue(true);
		}
	}

	/**
	 * Beacon line blocks are not removed or turned into another block by shape updates; updates that
	 * keep the same block (connections of bars, panes, fences, walls, door open/close) still apply.
	 */
	@Inject(method = "updateShape", at = @At("RETURN"), cancellable = true)
	private void hh$lineBlockKeepsShape(LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction direction,
			BlockPos neighbourPos, BlockState neighbourState, RandomSource random, CallbackInfoReturnable<BlockState> cir) {
		BlockState result = cir.getReturnValue();
		BlockState self = this.asState();
		if (result != self && !result.is(self.getBlock()) && BeaconServer.keepsLineBlock(level, pos)) {
			cir.setReturnValue(self);
		}
	}

	@Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true)
	private void hh$surviveOverTemporary(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (ArtificeServer.keepsSurviving(this.asState(), level, pos)) {
			cir.setReturnValue(true);
		}
	}
}

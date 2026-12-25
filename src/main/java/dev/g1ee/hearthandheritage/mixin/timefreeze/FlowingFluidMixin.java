package dev.g1ee.hearthandheritage.mixin.timefreeze;

import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FlowingFluid.class)
abstract class FlowingFluidMixin {
	/** Water from outside stops at the edge, and tries again until time goes on. */
	@Inject(method = "spreadTo", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$stopAtEdge(LevelAccessor accessor, BlockPos pos, BlockState state, Direction direction, FluidState target, CallbackInfo ci) {
		if (accessor instanceof Level level && TimeFreeze.isFrozen(level, pos)) {
			BlockPos source = pos.relative(direction.getOpposite());
			FluidState flowing = level.getFluidState(source);
			if (!flowing.isEmpty()) {
				level.scheduleTick(source, flowing.getType(), flowing.getType().getTickDelay(level));
			}
			ci.cancel();
		}
	}
}

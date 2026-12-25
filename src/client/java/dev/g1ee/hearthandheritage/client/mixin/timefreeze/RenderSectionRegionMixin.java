package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The terrain is made without blocks that are still on their way there. */
@Mixin(RenderSectionRegion.class)
abstract class RenderSectionRegionMixin implements BlockAndLightGetter {
	/** Nor does what is still on its way cast a shadow there. */
	@Override
	public int getBrightness(LightLayer layer, BlockPos pos) {
		return ClientFlight.brightness(layer, pos, BlockAndLightGetter.super.getBrightness(layer, pos));
	}

	@Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$notYetHere(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
		if (ClientFlight.isHidden(pos)) {
			cir.setReturnValue(Blocks.AIR.defaultBlockState());
		}
	}

	@Inject(method = "getFluidState", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$fluidNotYetHere(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
		if (ClientFlight.isHidden(pos)) {
			cir.setReturnValue(Fluids.EMPTY.defaultFluidState());
		}
	}
}

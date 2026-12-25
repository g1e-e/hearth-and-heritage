package dev.g1ee.hearthandheritage.client.mixin.sodium;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import net.caffeinemc.mods.sodium.client.world.LevelSlice;
import net.caffeinemc.mods.sodium.client.world.cloned.ChunkRenderContext;
import net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sodium's terrain, too, is made without blocks that are still on their way there. */
@Mixin(LevelSlice.class)
abstract class LevelSliceMixin {
	@Inject(method = "unpackBlockData", at = @At("RETURN"))
	private void hearthAndHeritage$notYetHere(BlockState[] blocks, ChunkRenderContext context, ClonedChunkSection section, CallbackInfo ci) {
		ClientFlight.hide(blocks, section.getPosition(), LevelSlice::getLocalBlockIndex);
	}

	@ModifyReturnValue(method = "getBrightness", at = @At("RETURN"))
	private int hearthAndHeritage$noShadowYet(int light, @Local(argsOnly = true) LightLayer layer, @Local(argsOnly = true) BlockPos pos) {
		return ClientFlight.brightness(layer, pos, light);
	}
}

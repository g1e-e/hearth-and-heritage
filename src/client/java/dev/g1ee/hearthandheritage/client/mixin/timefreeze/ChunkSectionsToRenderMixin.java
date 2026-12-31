package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenTerrain;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.sugar.Local;

/** Applied early: Sodium draws the terrain itself and cancels the rest, but Create still needs the copies. */
@Mixin(value = ChunkSectionsToRender.class, priority = 900)
abstract class ChunkSectionsToRenderMixin {
	@Shadow
	@Final
	private GpuTextureView textureView;

	@Inject(method = "renderGroup", at = @At("HEAD"))
	private void hearthAndHeritage$prepareFrozenTextures(ChunkSectionLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
		FrozenTerrain.prepare(textureView);
	}

	@WrapOperation(method = "renderGroup", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderPass;setPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"))
	private void hearthAndHeritage$frozenTextures(RenderPass pass, RenderPipeline pipeline, Operation<Void> original, @Local(argsOnly = true) GpuSampler sampler) {
		FrozenTerrain.setPipeline(pass, pipeline, sampler);
	}
}

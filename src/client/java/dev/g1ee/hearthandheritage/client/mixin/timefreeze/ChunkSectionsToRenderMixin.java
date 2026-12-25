package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.g1ee.hearthandheritage.client.flight.FlyingBlocks;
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

@Mixin(ChunkSectionsToRender.class)
abstract class ChunkSectionsToRenderMixin {
	@Shadow
	@Final
	private GpuTextureView textureView;

	@Inject(method = "renderGroup", at = @At("HEAD"))
	private void hearthAndHeritage$prepareFrozenTextures(ChunkSectionLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
		FrozenTerrain.prepare(textureView);
	}

	/** Around all of it, because Sodium replaces the rest. */
	@WrapMethod(method = "renderGroup")
	private void hearthAndHeritage$flyingBlocks(ChunkSectionLayerGroup group, GpuSampler sampler, Operation<Void> original) {
		original.call(group, sampler);
		FlyingBlocks.draw(group, sampler);
	}

	@WrapOperation(method = "renderGroup", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderPass;setPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"))
	private void hearthAndHeritage$frozenTextures(RenderPass pass, RenderPipeline pipeline, Operation<Void> original, @Local(argsOnly = true) GpuSampler sampler) {
		FrozenTerrain.setPipeline(pass, pipeline, sampler);
	}
}

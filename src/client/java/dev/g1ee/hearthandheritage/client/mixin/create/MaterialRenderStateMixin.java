package dev.g1ee.hearthandheritage.client.mixin.create;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.opengl.GlSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.zurrtum.create.client.flywheel.api.material.Material;
import com.zurrtum.create.client.flywheel.backend.engine.MaterialRenderState;
import dev.g1ee.hearthandheritage.client.timefreeze.FlywheelTextures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MaterialRenderState.class, remap = false)
abstract class MaterialRenderStateMixin {
	@Inject(method = "setupTexture", at = @At("TAIL"))
	private static void hearthAndHeritage$frozenTextures(Material material, CallbackInfo ci, @Local GlSampler sampler, @Local GpuTextureView texture) {
		FlywheelTextures.bind(texture, sampler);
	}
}

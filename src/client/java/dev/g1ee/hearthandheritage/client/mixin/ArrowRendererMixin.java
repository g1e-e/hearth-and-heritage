package dev.g1ee.hearthandheritage.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.g1ee.hearthandheritage.client.artifice.ArtificeProjectileDisplay;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ArrowRenderer;
import net.minecraft.client.renderer.entity.state.ArrowRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Arrows (and modded arrow-like projectiles using ArrowRenderer) fired through Artifice show the item fired. */
@Mixin(ArrowRenderer.class)
abstract class ArrowRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;Lnet/minecraft/client/renderer/entity/state/ArrowRenderState;F)V", at = @At("TAIL"))
	private void hh$extractDisplay(AbstractArrow arrow, ArrowRenderState state, float partialTicks, CallbackInfo ci) {
		ArtificeProjectileDisplay.extract(arrow, state);
	}

	@Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/ArrowRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V", at = @At("HEAD"), cancellable = true)
	private void hh$submitDisplay(ArrowRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
		if (ArtificeProjectileDisplay.submit(state, poseStack, collector, camera)) {
			ci.cancel();
		}
	}
}

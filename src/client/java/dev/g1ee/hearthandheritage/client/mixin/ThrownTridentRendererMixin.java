package dev.g1ee.hearthandheritage.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.g1ee.hearthandheritage.client.artifice.ArtificeProjectileDisplay;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ThrownTridentRenderer;
import net.minecraft.client.renderer.entity.state.ThrownTridentRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Per-item spot: the trident has its own renderer, so it gets the same display hook as arrows. */
@Mixin(ThrownTridentRenderer.class)
abstract class ThrownTridentRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/projectile/arrow/ThrownTrident;Lnet/minecraft/client/renderer/entity/state/ThrownTridentRenderState;F)V", at = @At("TAIL"))
	private void hh$extractDisplay(ThrownTrident trident, ThrownTridentRenderState state, float partialTicks, CallbackInfo ci) {
		ArtificeProjectileDisplay.extract(trident, state);
	}

	@Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/ThrownTridentRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V", at = @At("HEAD"), cancellable = true)
	private void hh$submitDisplay(ThrownTridentRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
		if (ArtificeProjectileDisplay.submit(state, poseStack, collector, camera)) {
			ci.cancel();
		}
	}
}

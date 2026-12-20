package dev.g1ee.hearthandheritage.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.g1ee.hearthandheritage.client.artifice.ClientTorsoPose;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Beacon halo: records the whole-model rotation the renderer applies to a player (vanilla swim /
 * fall-flying pitch, plus anything other mods add in setupRotations), for the halo to follow.
 */
@Mixin(LivingEntityRenderer.class)
abstract class LivingEntityRendererTorsoMixin {
	@WrapOperation(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
			at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;setupRotations(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;FF)V"))
	private void hh$captureTorsoRotation(LivingEntityRenderer<?, ?, ?> renderer, LivingEntityRenderState state, PoseStack poseStack, float bodyRot,
			float scale, Operation<Void> original) {
		if (!(state instanceof AvatarRenderState avatar)) {
			original.call(renderer, state, poseStack, bodyRot, scale);
			return;
		}
		Matrix4f before = ClientTorsoPose.beforeRotations(poseStack.last().pose());
		original.call(renderer, state, poseStack, bodyRot, scale);
		ClientTorsoPose.afterRotations(avatar, before, poseStack.last().pose());
	}
}

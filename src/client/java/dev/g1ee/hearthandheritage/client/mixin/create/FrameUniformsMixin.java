package dev.g1ee.hearthandheritage.client.mixin.create;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.zurrtum.create.client.flywheel.backend.engine.uniform.FrameUniforms;
import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Flywheel leaves out what is out of sight, going by where it is and not by where it is seen on its way after a
 * swap. So during a flight nothing is out of sight.
 */
@Mixin(value = FrameUniforms.class, remap = false)
abstract class FrameUniformsMixin {
	/** Six planes; everything is on the right side of a plane that is 0 * x + 0 * y + 0 * z + 1. */
	@Inject(method = "writePackedFrustumPlanes", at = @At("HEAD"), cancellable = true)
	private static void hearthAndHeritage$allInView(long ptr, Matrix4f viewProjection, CallbackInfo ci) {
		if (ClientFlight.isActive()) {
			MemoryUtil.memSet(ptr, 0, 96);
			for (int w : new int[]{48, 52, 56, 60, 88, 92}) {
				MemoryUtil.memPutFloat(ptr + w, 1.0F);
			}
			ci.cancel();
		}
	}

	/** Only used to tell what is hidden behind something else. When all seems huge, only what is behind everything is. */
	@ModifyExpressionValue(method = "writeCullData", at = {@At(value = "INVOKE", target = "Lorg/joml/Matrix4f;m00()F"), @At(value = "INVOKE", target = "Lorg/joml/Matrix4f;m11()F")})
	private static float hearthAndHeritage$notHidden(float scale) {
		return ClientFlight.isActive() ? 1.0E4F : scale;
	}
}

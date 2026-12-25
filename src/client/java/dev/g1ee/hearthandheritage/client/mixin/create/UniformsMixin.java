package dev.g1ee.hearthandheritage.client.mixin.create;

import com.zurrtum.create.client.flywheel.backend.engine.uniform.Uniforms;
import com.zurrtum.create.client.flywheel.backend.gl.shader.GlProgram;
import dev.g1ee.hearthandheritage.client.timefreeze.FlywheelTextures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Uniforms.class, remap = false)
abstract class UniformsMixin {
	@Inject(method = "setUniformBlockBindings", at = @At("TAIL"))
	private static void hearthAndHeritage$flight(GlProgram program, CallbackInfo ci) {
		FlywheelTextures.linkedAny(program);
	}

	@Inject(method = "bindAll", at = @At("TAIL"))
	private static void hearthAndHeritage$bindFlight(CallbackInfo ci) {
		FlywheelTextures.bindFlight();
	}
}

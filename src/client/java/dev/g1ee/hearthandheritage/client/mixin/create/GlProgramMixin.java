package dev.g1ee.hearthandheritage.client.mixin.create;

import com.zurrtum.create.client.flywheel.backend.gl.GlTextureUnit;
import com.zurrtum.create.client.flywheel.backend.gl.shader.GlProgram;
import dev.g1ee.hearthandheritage.client.timefreeze.FlywheelTextures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GlProgram.class, remap = false)
abstract class GlProgramMixin {
	/** Flywheel tells its programs once where to find their textures. */
	@Inject(method = "setSamplerBinding(Ljava/lang/String;Lcom/zurrtum/create/client/flywheel/backend/gl/GlTextureUnit;)V", at = @At("TAIL"))
	private void hearthAndHeritage$frozenTextures(String name, GlTextureUnit unit, CallbackInfo ci) {
		if (name.equals("flw_diffuseTex")) {
			FlywheelTextures.linked((GlProgram) (Object) this);
		}
	}
}

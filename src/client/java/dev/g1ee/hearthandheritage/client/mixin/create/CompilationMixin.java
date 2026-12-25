package dev.g1ee.hearthandheritage.client.mixin.create;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.zurrtum.create.client.flywheel.backend.compile.core.Compilation;
import dev.g1ee.hearthandheritage.client.timefreeze.FlywheelTextures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = Compilation.class, remap = false)
abstract class CompilationMixin {
	@ModifyExpressionValue(method = "appendComponent", at = @At(value = "INVOKE", target = "Lcom/zurrtum/create/client/flywheel/backend/glsl/SourceComponent;source()Ljava/lang/String;"))
	private String hearthAndHeritage$frozenTextures(String source) {
		return FlywheelTextures.shader(source);
	}
}

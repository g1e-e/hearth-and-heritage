package dev.g1ee.hearthandheritage.client.mixin.sodium;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.g1ee.hearthandheritage.client.timefreeze.SodiumTerrain;
import net.caffeinemc.mods.sodium.client.gl.shader.GlShader;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderType;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = GlShader.class, remap = false)
abstract class GlShaderMixin {
	/** Sodium's own shaders. Those of shader packs are up to the mixin into Iris. */
	@ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/gl/shader/ShaderParser$ParsedShader;src()Ljava/lang/String;"))
	private String hearthAndHeritage$frozenTextures(String source, @Local(argsOnly = true) ShaderType type, @Local(argsOnly = true) Identifier name) {
		if (!name.getNamespace().equals("sodium") || !name.getPath().startsWith("blocks/block_layer_opaque")) {
			return source;
		}
		return type == ShaderType.VERTEX ? SodiumTerrain.vertexShader(source) : SodiumTerrain.fragmentShader(source, "u_BlockTex|sampler|source");
	}
}

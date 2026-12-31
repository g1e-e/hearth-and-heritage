package dev.g1ee.hearthandheritage.client.mixin.iris;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.logging.LogUtils;
import dev.g1ee.hearthandheritage.client.timefreeze.SodiumTerrain;
import net.caffeinemc.mods.sodium.client.gl.shader.GlShader;
import net.irisshaders.iris.pipeline.programs.SodiumPrograms;
import net.irisshaders.iris.pipeline.transform.PatchShaderType;
import org.spongepowered.asm.mixin.Mixin;

import java.util.EnumMap;
import java.util.Map;

@Mixin(value = SodiumPrograms.class, remap = false)
abstract class SodiumProgramsMixin {
	/** The shaders of a pack, once Iris has made them fit for Sodium. */
	@WrapMethod(method = "createGlShaders")
	private Map<PatchShaderType, GlShader> hearthAndHeritage$frozenTextures(String pass, Map<PatchShaderType, String> sources, Operation<Map<PatchShaderType, GlShader>> original) {
		String vertex = sources.get(PatchShaderType.VERTEX);
		String fragment = sources.get(PatchShaderType.FRAGMENT);
		// Shaders in between would have to pass on where the vertices are.
		if (vertex == null || fragment == null || sources.get(PatchShaderType.GEOMETRY) != null || sources.get(PatchShaderType.TESS_EVAL) != null || !SodiumTerrain.fits(vertex)) {
			return original.call(pass, sources);
		}
		Map<PatchShaderType, String> changed = new EnumMap<>(sources);
		changed.put(PatchShaderType.VERTEX, SodiumTerrain.vertexShader(vertex));
		changed.put(PatchShaderType.FRAGMENT, SodiumTerrain.fragmentShader(fragment, "gtexture|tex"));
		try {
			return original.call(pass, changed);
		} catch (RuntimeException e) {
			LogUtils.getLogger().warn("Animated textures of blocks will not freeze with this shader pack ({})", pass, e);
			return original.call(pass, sources);
		}
	}
}

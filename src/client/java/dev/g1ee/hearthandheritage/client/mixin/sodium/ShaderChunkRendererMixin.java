package dev.g1ee.hearthandheritage.client.mixin.sodium;

import com.llamalad7.mixinextras.sugar.Local;
import dev.g1ee.hearthandheritage.client.timefreeze.SodiumTerrain;
import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ShaderChunkRenderer.class, remap = false)
abstract class ShaderChunkRendererMixin {
	@Shadow
	protected GlProgram<ChunkShaderInterface> activeProgram;

	@Inject(method = "begin", at = @At("TAIL"))
	private void hearthAndHeritage$frozenTextures(CallbackInfo ci, @Local(argsOnly = true) TerrainRenderPass pass) {
		// Not if Sodium has changed so much that the other mixins do not fit any more.
		if ((Object) activeProgram instanceof SodiumTerrain.Program program) {
			SodiumTerrain.bind(program.hearthAndHeritage$uniforms(), pass.getAtlas());
		}
	}
}

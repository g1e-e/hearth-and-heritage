package dev.g1ee.hearthandheritage.client.mixin.sodium;

import dev.g1ee.hearthandheritage.client.timefreeze.SodiumTerrain;
import net.caffeinemc.mods.sodium.client.gl.GlObject;
import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = GlProgram.class, remap = false)
abstract class GlProgramMixin extends GlObject implements SodiumTerrain.Program {
	@Unique
	private SodiumTerrain.Uniforms hearthAndHeritage$uniforms;

	@Override
	public SodiumTerrain.Uniforms hearthAndHeritage$uniforms() {
		if (hearthAndHeritage$uniforms == null) {
			hearthAndHeritage$uniforms = SodiumTerrain.Uniforms.of(handle());
		}
		return hearthAndHeritage$uniforms;
	}
}

package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import dev.g1ee.hearthandheritage.client.timefreeze.FrozenParticles;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleEngine.class)
abstract class ParticleEngineMixin {
	/** They would pile up. */
	@Inject(method = "add", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$noNewParticles(Particle particle, CallbackInfo ci) {
		if (FrozenParticles.isFrozen(particle)) {
			ci.cancel();
		}
	}
}

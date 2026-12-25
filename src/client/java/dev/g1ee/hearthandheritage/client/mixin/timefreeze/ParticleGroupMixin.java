package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import dev.g1ee.hearthandheritage.client.timefreeze.FrozenParticles;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleGroup.class)
abstract class ParticleGroupMixin {
	@Inject(method = "tickParticle", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$frozenParticle(Particle particle, CallbackInfo ci) {
		if (FrozenParticles.isFrozen(particle)) {
			ci.cancel();
		}
	}
}

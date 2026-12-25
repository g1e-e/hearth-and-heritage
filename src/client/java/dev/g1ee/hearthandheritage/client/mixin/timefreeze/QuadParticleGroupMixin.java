package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenParticles;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(QuadParticleGroup.class)
abstract class QuadParticleGroupMixin {
	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/SingleQuadParticle;extract(Lnet/minecraft/client/renderer/state/level/QuadParticleRenderState;Lnet/minecraft/client/Camera;F)V"))
	private void hearthAndHeritage$frozenParticle(SingleQuadParticle particle, QuadParticleRenderState state, Camera camera, float partialTick, Operation<Void> original) {
		// Before it is drawn somewhere else, because frozen or not is up to where it really is.
		float at = FrozenParticles.partialTick(particle, partialTick);
		FrozenParticles.inFlight(particle, () -> original.call(particle, state, camera, at));
	}
}

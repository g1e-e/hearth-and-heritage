package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import dev.g1ee.hearthandheritage.client.timefreeze.ClientFreeze;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(Entity.class)
abstract class EntityPositionMixin {
	/**
	 * The client works out by itself where shots fly, a little off from where they are for the server, which puts
	 * them right now and then. For a frozen one that waits, or it would twitch in the middle of the frozen cube.
	 */
	@Inject(method = "moveOrInterpolateTo(Ljava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;)V", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$later(Optional<Vec3> position, Optional<Float> yRot, Optional<Float> xRot, CallbackInfo ci) {
		if (ClientFreeze.correctLater((Entity) (Object) this, position, yRot, xRot)) {
			ci.cancel();
		}
	}
}

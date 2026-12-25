package dev.g1ee.hearthandheritage.mixin.timefreeze;

import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class EntityMixin {
	/** Pistons, contraptions and the like cannot shove it along. */
	@Inject(method = "move", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$frozenInPlace(MoverType type, Vec3 delta, CallbackInfo ci) {
		if (TimeFreeze.isFrozen((Entity) (Object) this)) {
			ci.cancel();
		}
	}

	/** Others brushing against it would add up to one big shove when time goes on. */
	@Inject(method = "push(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$notPushed(Entity other, CallbackInfo ci) {
		if (TimeFreeze.isFrozen((Entity) (Object) this) || TimeFreeze.isFrozen(other)) {
			ci.cancel();
		}
	}
}

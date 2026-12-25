package dev.g1ee.hearthandheritage.mixin.create;

import com.zurrtum.create.content.contraptions.AbstractContraptionEntity;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Whoever stands on a frozen contraption is not carried along with the motion it had. */
@Mixin(AbstractContraptionEntity.class)
abstract class AbstractContraptionEntityMixin {
	@Inject(method = "getContactPointMotion", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$standStill(Vec3 point, CallbackInfoReturnable<Vec3> cir) {
		if (TimeFreeze.isFrozen((Entity) (Object) this)) {
			cir.setReturnValue(Vec3.ZERO);
		}
	}
}

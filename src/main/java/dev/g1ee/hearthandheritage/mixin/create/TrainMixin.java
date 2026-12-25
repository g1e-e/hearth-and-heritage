package dev.g1ee.hearthandheritage.mixin.create;

import com.zurrtum.create.content.trains.entity.Train;
import dev.g1ee.hearthandheritage.compat.CreateSupport;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Trains drive by themselves, apart from the entities of their carriages. A frozen one still occupies its track. */
@Mixin(Train.class)
abstract class TrainMixin {
	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$standStill(Level level, CallbackInfo ci) {
		if (CreateSupport.isFrozen((Train) (Object) this)) {
			ci.cancel();
		}
	}
}

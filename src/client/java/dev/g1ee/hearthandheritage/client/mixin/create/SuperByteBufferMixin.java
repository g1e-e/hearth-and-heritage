package dev.g1ee.hearthandheritage.client.mixin.create;

import com.zurrtum.create.client.catnip.render.SuperByteBuffer;
import com.zurrtum.create.client.catnip.render.SuperByteBufferRenderState;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenVisuals;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Without Flywheel, for example with shader packs, Create uses what it draws with again after each frame. Not what is frozen. */
@Mixin(value = SuperByteBuffer.class, remap = false)
abstract class SuperByteBufferMixin {
	@Shadow
	public abstract SuperByteBuffer keepAlive();

	@Inject(method = "extractRenderState", at = @At("HEAD"))
	private void hearthAndHeritage$keepFrozen(CallbackInfoReturnable<SuperByteBufferRenderState> cir) {
		if (FrozenVisuals.isKeeping()) {
			keepAlive();
		}
	}
}

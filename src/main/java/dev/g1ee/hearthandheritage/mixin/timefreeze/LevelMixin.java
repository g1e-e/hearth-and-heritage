package dev.g1ee.hearthandheritage.mixin.timefreeze;

import dev.g1ee.hearthandheritage.timefreeze.FrozenBoxes;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
abstract class LevelMixin implements FrozenBoxes.Holder {
	@Unique
	private final FrozenBoxes hearthAndHeritage$frozenBoxes = new FrozenBoxes();

	@Override
	public FrozenBoxes hearthAndHeritage$frozenBoxes() {
		return hearthAndHeritage$frozenBoxes;
	}

	/** Asked before a block entity ticks or a block event (a piston, a note block) runs. Those events wait. */
	@Inject(method = "shouldTickBlocksAt(Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$frozenBlock(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (TimeFreeze.isFrozen((Level) (Object) this, pos)) {
			cir.setReturnValue(false);
		}
	}
}

package dev.g1ee.hearthandheritage.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Consumer;

@Mixin(value = SubLevelContainer.class, remap = false)
abstract class SubLevelContainerMixin {
	/**
	 * A structure that falls apart adds new ones to the list while Sable goes through it, which crashes the game
	 * once there are more than ten. Cutting one up gets there quickly, so this goes through a copy. Not required,
	 * for when Sable fixes it.
	 */
	@WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Ljava/util/List;forEach(Ljava/util/function/Consumer;)V", ordinal = 0), require = 0)
	private void hearthAndHeritage$tickCopy(List<SubLevel> structures, Consumer<SubLevel> tick, Operation<Void> original) {
		original.call(List.copyOf(structures), tick);
	}
}

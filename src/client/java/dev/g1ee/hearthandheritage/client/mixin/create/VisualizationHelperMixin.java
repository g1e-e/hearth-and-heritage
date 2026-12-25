package dev.g1ee.hearthandheritage.client.mixin.create;

import com.zurrtum.create.client.flywheel.lib.visualization.VisualizationHelper;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenFlywheel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The game draws a minecart itself while it flies over after a swap. */
@Mixin(value = VisualizationHelper.class, remap = false)
abstract class VisualizationHelperMixin {
	@Inject(method = "skipVanillaRender(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true)
	private static void hearthAndHeritage$handedOver(Entity entity, CallbackInfoReturnable<Boolean> cir) {
		if (FrozenFlywheel.isHandedOver(entity)) {
			cir.setReturnValue(false);
		}
	}
}

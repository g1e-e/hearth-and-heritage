package dev.g1ee.hearthandheritage.mixin.timefreeze;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(TickRateManager.class)
abstract class TickRateManagerMixin {
	/** Both sides ask this before they tick an entity, for {@code /tick freeze}. */
	@ModifyReturnValue(method = "isEntityFrozen", at = @At("RETURN"))
	private boolean hearthAndHeritage$frozenEntity(boolean frozen, Entity entity) {
		return frozen || TimeFreeze.isFrozen(entity);
	}
}

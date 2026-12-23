package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.worldheart.WorldHeartRitual;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LightningBolt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LightningBolt.class)
abstract class LightningBoltMixin {
	/** Vanilla calls this once per bolt, on the server, when it strikes. */
	@Inject(method = "powerLightningRod", at = @At("HEAD"))
	private void hearthAndHeritage$strike(CallbackInfo ci) {
		LightningBolt bolt = (LightningBolt) (Object) this;
		if (bolt.level() instanceof ServerLevel level) {
			WorldHeartRitual.onLightning(level, bolt.blockPosition());
		}
	}
}

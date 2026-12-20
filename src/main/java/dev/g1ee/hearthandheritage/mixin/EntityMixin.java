package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.platform.PlayerData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.ValueInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Takes over this mod's player data saved by the NeoForge version (neoforge:attachments). */
@Mixin(Entity.class)
abstract class EntityMixin {
	@Inject(method = "load", at = @At("TAIL"))
	private void hh$migrateNeoForgeData(ValueInput input, CallbackInfo ci) {
		PlayerData.migrateNeoForge((Entity) (Object) this, input);
	}
}

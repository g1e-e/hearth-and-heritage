package dev.g1ee.hearthandheritage.heritage.artifice.mixin;

import dev.g1ee.hhtest.sound.SoundCapture;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** GameTest-only: records positional sound plays. */
@Mixin(Level.class)
abstract class SoundCaptureTestMixin {
	@Inject(method = "playSound(Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V", at = @At("HEAD"))
	private void hhtest$captureSound(Entity except, double x, double y, double z, SoundEvent sound, SoundSource source, float volume, float pitch, CallbackInfo ci) {
		SoundCapture.record(except, x, y, z, sound, source, volume, pitch);
	}
}

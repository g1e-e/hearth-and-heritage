package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.audio.Channel;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** A sound that comes from inside a box stops, and goes on from there with everything else. */
@Mixin(SoundEngine.class)
abstract class SoundEngineMixin {
	@Shadow
	@Final
	private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;
	@Unique
	private final Set<SoundInstance> hearthAndHeritage$paused = new HashSet<>();

	@Unique
	private static boolean hearthAndHeritage$isFrozen(SoundInstance sound) {
		ClientLevel level = Minecraft.getInstance().level;
		return level != null && !sound.isRelative() && sound.getAttenuation() != SoundInstance.Attenuation.NONE
				&& TimeFreeze.isFrozen(level, sound.getX(), sound.getY(), sound.getZ());
	}

	@Inject(method = "tickInGameSound", at = @At("HEAD"))
	private void hearthAndHeritage$pauseFrozen(CallbackInfo ci) {
		ClientLevel level = Minecraft.getInstance().level;
		if (hearthAndHeritage$paused.isEmpty() && (level == null || TimeFreeze.boxes(level).isEmpty())) {
			return;
		}
		hearthAndHeritage$paused.retainAll(instanceToChannel.keySet());
		instanceToChannel.forEach((sound, channel) -> {
			if (hearthAndHeritage$isFrozen(sound)) {
				hearthAndHeritage$paused.add(sound);
				channel.execute(Channel::pause);
			} else if (hearthAndHeritage$paused.remove(sound)) {
				channel.execute(Channel::unpause);
			}
		});
	}

	@WrapWithCondition(method = "tickInGameSound", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/sounds/TickableSoundInstance;tick()V", ordinal = 0))
	private boolean hearthAndHeritage$frozenSound(TickableSoundInstance sound) {
		return !hearthAndHeritage$isFrozen(sound);
	}
}

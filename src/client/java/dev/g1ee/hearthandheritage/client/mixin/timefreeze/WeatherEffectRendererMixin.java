package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import dev.g1ee.hearthandheritage.client.timefreeze.FrozenRain;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WeatherEffectRenderer.class)
abstract class WeatherEffectRendererMixin {
	@Unique
	private final FrozenRain hearthAndHeritage$rain = new FrozenRain();
	@Unique
	private final FrozenRain hearthAndHeritage$snow = new FrozenRain();

	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void hearthAndHeritage$stopRain(Level level, int ticks, float partialTick, Vec3 camera, WeatherRenderState state, CallbackInfo ci) {
		hearthAndHeritage$rain.cut(state.rainColumns);
		hearthAndHeritage$snow.cut(state.snowColumns);
	}
}

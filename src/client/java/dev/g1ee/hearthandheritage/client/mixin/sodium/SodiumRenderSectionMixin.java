package dev.g1ee.hearthandheritage.client.mixin.sodium;

import dev.g1ee.hearthandheritage.client.flight.SodiumTerrain;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkUpdateTypes;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tells when a part of the terrain is up to date. */
@Mixin(value = RenderSection.class, remap = false)
abstract class SodiumRenderSectionMixin implements SodiumTerrain.Part {
	@Unique
	private boolean hearthAndHeritage$outdated;

	@Shadow
	public abstract int getPendingUpdate();

	@Inject(method = "setPendingUpdate", at = @At("RETURN"))
	private void hearthAndHeritage$marked(int type, long now, CallbackInfo ci) {
		hearthAndHeritage$outdated |= hearthAndHeritage$isWaiting();
	}

	@Inject(method = "retrievePendingBuildOutput", at = @At("RETURN"))
	private void hearthAndHeritage$made(CallbackInfoReturnable<ChunkBuildOutput> cir) {
		if (cir.getReturnValue() != null && !hearthAndHeritage$isWaiting()) {
			hearthAndHeritage$outdated = false;
		}
	}

	@Unique
	private boolean hearthAndHeritage$isWaiting() {
		return ChunkUpdateTypes.isRebuild(getPendingUpdate()) || ChunkUpdateTypes.isInitialBuild(getPendingUpdate());
	}

	@Override
	public boolean hearthAndHeritage$looksLikeNow() {
		return !hearthAndHeritage$outdated;
	}
}

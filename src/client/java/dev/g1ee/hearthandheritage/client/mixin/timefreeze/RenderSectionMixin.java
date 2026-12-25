package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tells when a part of the terrain is up to date. The queue for all of them can be busy for long, with others far away. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class RenderSectionMixin implements ClientFlight.TerrainPart {
	@Unique
	private SectionRenderDispatcher.RenderSection.@Nullable CompileTask hearthAndHeritage$last;

	@Shadow
	public abstract boolean isDirty();

	@Inject(method = "createCompileTask", at = @At("RETURN"))
	private void hearthAndHeritage$remember(CallbackInfoReturnable<SectionRenderDispatcher.RenderSection.CompileTask> cir) {
		hearthAndHeritage$last = cir.getReturnValue();
	}

	/** Near the player it can be made at once, without the queue. */
	@Inject(method = "compileSync", at = @At("RETURN"))
	private void hearthAndHeritage$made(CallbackInfo ci) {
		hearthAndHeritage$last = null;
	}

	/** One that nobody can see is not made again and stays dirty. */
	@Override
	public boolean hearthAndHeritage$isDone() {
		return isDirty() || hearthAndHeritage$looksLikeNow();
	}

	@Override
	public boolean hearthAndHeritage$looksLikeNow() {
		return !isDirty() && (hearthAndHeritage$last == null || ((CompileTaskAccessor) hearthAndHeritage$last).getIsCompleted().get());
	}
}

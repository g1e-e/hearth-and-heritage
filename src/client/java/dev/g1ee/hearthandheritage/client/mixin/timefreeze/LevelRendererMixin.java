package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.g1ee.hearthandheritage.client.timefreeze.BoxOutlines;
import dev.g1ee.hearthandheritage.client.timefreeze.ClientFreeze;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenTextures;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenVisuals;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Shadow
	private @Nullable ClientLevel level;

	@Shadow
	public abstract Gizmos.TemporaryCollection collectPerFrameGizmos();

	@Inject(method = "extractLevel", at = @At("HEAD"))
	private void hearthAndHeritage$placeBoxes(DeltaTracker deltaTracker, Camera camera, float partialTick, CallbackInfo ci) {
		if (level != null) {
			ClientFreeze.beforeFrame(level, partialTick);
		}
	}

	@Inject(method = "extractLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/debug/DebugRenderer;emitGizmos(Lnet/minecraft/client/renderer/culling/Frustum;DDDF)V", shift = At.Shift.AFTER))
	private void hearthAndHeritage$drawBoxes(DeltaTracker deltaTracker, Camera camera, float partialTick, CallbackInfo ci) {
		try (Gizmos.TemporaryCollection ignored = collectPerFrameGizmos()) {
			BoxOutlines.draw();
		}
	}

	@Inject(method = "renderLevel", at = @At("HEAD"))
	private void hearthAndHeritage$drawingLevel(CallbackInfo ci) {
		FrozenTextures.drawingLevel(true);
	}

	@Inject(method = "renderLevel", at = @At("RETURN"))
	private void hearthAndHeritage$drewLevel(CallbackInfo ci, @Local(argsOnly = true) CameraRenderState camera, @Local(argsOnly = true) Matrix4fc view) {
		FrozenTextures.drawingLevel(false);
		BoxOutlines.drawLater(camera, view);
	}

	@WrapMethod(method = "extractEntity")
	private EntityRenderState hearthAndHeritage$frozenEntity(Entity entity, float partialTick, Operation<EntityRenderState> original) {
		if (!ClientFreeze.isActive()) {
			return original.call(entity, partialTick);
		}
		// The game would show something that stands still at the end of its last tick; it stopped halfway.
		return FrozenVisuals.entity(entity, () -> original.call(entity, Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true)));
	}
}

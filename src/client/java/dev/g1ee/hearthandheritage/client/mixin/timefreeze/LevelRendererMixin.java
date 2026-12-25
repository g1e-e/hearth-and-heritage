package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import dev.g1ee.hearthandheritage.client.timefreeze.BoxOutlines;
import dev.g1ee.hearthandheritage.client.timefreeze.ClientFreeze;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenTextures;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenVisuals;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.SectionPos;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.IdentityHashMap;
import java.util.Map;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Shadow
	private @Nullable ClientLevel level;

	@Shadow
	@Final
	private BlockEntityRenderDispatcher blockEntityRenderDispatcher;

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
	private void hearthAndHeritage$drewLevel(CallbackInfo ci) {
		FrozenTextures.drawingLevel(false);
	}

	@WrapMethod(method = "extractEntity")
	private EntityRenderState hearthAndHeritage$frozenEntity(Entity entity, float partialTick, Operation<EntityRenderState> original) {
		// The game would show something that stands still at the end of its last tick; it stopped halfway.
		EntityRenderState state = ClientFreeze.isActive()
				? FrozenVisuals.entity(entity, Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true), at -> original.call(entity, at)) : original.call(entity, partialTick);
		Vec3 off = ClientFlight.displacement(entity);
		if (!off.equals(Vec3.ZERO)) {
			hearthAndHeritage$flying.put(state, off);
		}
		return state;
	}

	// --- in flight after a swap -------------------------------------------------------------------

	/** How far from where they are the entities of this frame are drawn. */
	@Unique
	private final Map<EntityRenderState, Vec3> hearthAndHeritage$flying = new IdentityHashMap<>();

	@Inject(method = "extractVisibleEntities", at = @At("HEAD"))
	private void hearthAndHeritage$noneFlying(CallbackInfo ci) {
		hearthAndHeritage$flying.clear();
	}

	/** Where they are can be out of sight while they are not. */
	@ModifyExpressionValue(method = "extractVisibleEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z"))
	private boolean hearthAndHeritage$isFlyingInSight(boolean inSight, @Local Entity entity) {
		return inSight || ClientFlight.isFlying(entity);
	}

	@ModifyExpressionValue(method = "extractVisibleEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiledAndVisible(Lnet/minecraft/core/BlockPos;)Z"))
	private boolean hearthAndHeritage$isFlyingOverTerrain(boolean compiled, @Local Entity entity) {
		return compiled || ClientFlight.isFlying(entity);
	}

	@WrapOperation(method = "submitEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V"))
	private void hearthAndHeritage$flyingEntity(EntityRenderDispatcher dispatcher, EntityRenderState state, CameraRenderState camera, double x, double y, double z, PoseStack pose,
			SubmitNodeCollector output, Operation<Void> original) {
		Vec3 off = hearthAndHeritage$flying.getOrDefault(state, Vec3.ZERO);
		original.call(dispatcher, state, camera, x + off.x, y + off.y, z + off.z, pose, output);
	}

	@Unique
	private final Map<BlockEntityRenderState, Vec3> hearthAndHeritage$flyingBlocks = new IdentityHashMap<>();

	@WrapOperation(method = "extractVisibleBlockEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;"))
	private @Nullable BlockEntityRenderState hearthAndHeritage$isBlockFlying(BlockEntityRenderDispatcher dispatcher, BlockEntity entity, float partialTick,
			ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress, Operation<BlockEntityRenderState> original) {
		BlockEntityRenderState state = original.call(dispatcher, entity, partialTick, breakProgress);
		if (state != null && ClientFlight.isActive()) {
			hearthAndHeritage$flyingBlocks.put(state, ClientFlight.displacement(entity));
		}
		return state;
	}

	/** The terrain does not know about these until they have landed. Around all of it, because Sodium replaces the rest. */
	@WrapMethod(method = "extractVisibleBlockEntities")
	private void hearthAndHeritage$flyingBlockEntities(Camera camera, float partialTick, LevelRenderState output, Operation<Void> original) {
		hearthAndHeritage$flyingBlocks.clear();
		original.call(camera, partialTick, output);
		if (level == null) {
			return;
		}
		for (BlockEntity entity : ClientFlight.blockEntities(level)) {
			BlockEntityRenderer<BlockEntity, ?> renderer = blockEntityRenderDispatcher.getRenderer(entity);
			BlockEntityRenderState state = renderer == null || renderer.shouldRenderOffScreen() ? null : blockEntityRenderDispatcher.tryExtractRenderState(entity, partialTick, null);
			if (state != null) {
				hearthAndHeritage$flyingBlocks.put(state, ClientFlight.displacement(entity));
				output.blockEntityRenderStates.add(state);
			}
		}
	}

	@Inject(method = "submitBlockEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;submit(Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"))
	private void hearthAndHeritage$flyingBlockEntity(PoseStack pose, LevelRenderState levelState, SubmitNodeStorage output, CallbackInfo ci, @Local BlockEntityRenderState state) {
		Vec3 off = hearthAndHeritage$flyingBlocks.getOrDefault(state, Vec3.ZERO);
		pose.translate(off.x, off.y, off.z);
	}

	/** Blocks that have moved already are still seen in their old places until they fly off. */
	@ModifyExpressionValue(method = "compileSections", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;isDirty()Z"))
	private boolean hearthAndHeritage$holdTerrain(boolean dirty, @Local SectionRenderDispatcher.RenderSection section) {
		long at = section.getSectionNode();
		return dirty && !ClientFlight.holds(SectionPos.x(at), SectionPos.y(at), SectionPos.z(at));
	}
}

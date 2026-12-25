package dev.g1ee.hearthandheritage.client.mixin.create;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.zurrtum.create.client.flywheel.api.task.Plan;
import com.zurrtum.create.client.flywheel.api.visual.DynamicVisual;
import com.zurrtum.create.client.flywheel.api.visual.TickableVisual;
import com.zurrtum.create.client.flywheel.api.visual.Visual;
import com.zurrtum.create.client.flywheel.api.visualization.VisualizationContext;
import com.zurrtum.create.client.flywheel.impl.visualization.storage.Storage;
import com.zurrtum.create.client.flywheel.lib.task.ConditionalPlan;
import com.zurrtum.create.client.flywheel.lib.task.functional.ConsumerWithContext;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenFlywheel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** Flywheel draws most of Create, and animates it itself instead of asking the renderer each frame. */
@Mixin(value = Storage.class, remap = false)
abstract class StorageMixin<T> {
	@Shadow
	@Final
	private Map<T, Visual> visuals;

	@ModifyArg(method = {"framePlan", "tickPlan"}, at = @At(value = "INVOKE", target = "Lcom/zurrtum/create/client/flywheel/lib/task/ForEachPlan;of(Lcom/zurrtum/create/client/flywheel/lib/task/functional/SupplierWithContext$Ignored;Lcom/zurrtum/create/client/flywheel/lib/task/functional/ConsumerWithContext;)Lcom/zurrtum/create/client/flywheel/lib/task/ForEachPlan;"), index = 1)
	private <V, C> ConsumerWithContext<V, C> hearthAndHeritage$skipFrozen(ConsumerWithContext<V, C> action) {
		return (visual, context) -> {
			if (!FrozenFlywheel.isFrozen(visual)) {
				action.accept(visual, context);
			}
		};
	}

	@ModifyExpressionValue(method = "setup", at = @At(value = "INVOKE", target = "Lcom/zurrtum/create/client/flywheel/api/visual/DynamicVisual;planFrame()Lcom/zurrtum/create/client/flywheel/api/task/Plan;"))
	private Plan<DynamicVisual.Context> hearthAndHeritage$holdFrames(Plan<DynamicVisual.Context> plan, @Local(argsOnly = true) Visual visual) {
		return ConditionalPlan.<DynamicVisual.Context>on(() -> !FrozenFlywheel.isFrozen(visual)).then(plan);
	}

	@ModifyExpressionValue(method = "setup", at = @At(value = "INVOKE", target = "Lcom/zurrtum/create/client/flywheel/api/visual/TickableVisual;planTick()Lcom/zurrtum/create/client/flywheel/api/task/Plan;"))
	private Plan<TickableVisual.Context> hearthAndHeritage$holdTicks(Plan<TickableVisual.Context> plan, @Local(argsOnly = true) Visual visual) {
		return ConditionalPlan.<TickableVisual.Context>on(() -> !FrozenFlywheel.isFrozen(visual)).then(plan);
	}

	/** Those it gets back when they have landed. */
	@Inject(method = "add", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$addLater(VisualizationContext visualizationContext, T object, float partialTick, CallbackInfo ci) {
		if (FrozenFlywheel.isHandedOver(object)) {
			ci.cancel();
		}
	}

	@Inject(method = "update", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$updateLater(T object, float partialTick, CallbackInfo ci) {
		if (FrozenFlywheel.updateLater(visuals.get(object))) {
			ci.cancel();
		}
	}
}

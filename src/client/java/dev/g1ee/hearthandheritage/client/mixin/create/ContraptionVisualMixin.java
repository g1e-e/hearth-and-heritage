package dev.g1ee.hearthandheritage.client.mixin.create;

import com.zurrtum.create.client.content.contraptions.render.ContraptionVisual;
import com.zurrtum.create.client.flywheel.api.visual.DynamicVisual;
import com.zurrtum.create.client.flywheel.api.visualization.VisualizationContext;
import com.zurrtum.create.client.flywheel.lib.visual.AbstractEntityVisual;
import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenFlywheel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** Draws a contraption where it is on its way after a swap. */
@Mixin(value = ContraptionVisual.class, remap = false)
abstract class ContraptionVisualMixin<E extends Entity> extends AbstractEntityVisual<E> implements FrozenFlywheel.Moving {
	private ContraptionVisualMixin(VisualizationContext context, E entity, float partialTick) {
		super(context, entity, partialTick);
	}

	@Shadow
	protected abstract void beginFrame(DynamicVisual.Context context);

	@Override
	public void hearthAndHeritage$place(DynamicVisual.Context context) {
		beginFrame(context);
	}

	@ModifyArgs(method = "setEmbeddingMatrices", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V"))
	private void hearthAndHeritage$flying(Args args) {
		Vec3 off = ClientFlight.displacement(entity);
		args.set(0, args.<Double>get(0) + off.x);
		args.set(1, args.<Double>get(1) + off.y);
		args.set(2, args.<Double>get(2) + off.z);
	}
}

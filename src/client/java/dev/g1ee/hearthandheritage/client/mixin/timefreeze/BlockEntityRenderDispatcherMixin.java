package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import dev.g1ee.hearthandheritage.client.timefreeze.ClientFreeze;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenVisuals;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BlockEntityRenderDispatcher.class)
abstract class BlockEntityRenderDispatcherMixin {
	@WrapMethod(method = "tryExtractRenderState")
	private <E extends BlockEntity, S extends BlockEntityRenderState> @Nullable S hearthAndHeritage$frozenBlockEntity(E entity, float partialTick,
			ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress, Operation<S> original) {
		if (ClientFlight.hasLeft(entity)) {
			return null;
		}
		if (!ClientFreeze.isActive()) {
			return original.call(entity, partialTick, breakProgress);
		}
		return FrozenVisuals.blockEntity(entity, () -> original.call(entity, partialTick, breakProgress));
	}
}

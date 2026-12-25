package dev.g1ee.hearthandheritage.client.mixin.create;

import com.zurrtum.create.client.flywheel.api.backend.RenderContext;
import com.zurrtum.create.client.flywheel.impl.visualization.VisualManagerImpl;
import com.zurrtum.create.client.flywheel.impl.visualization.VisualizationManagerImpl;
import com.zurrtum.create.client.flywheel.impl.visualization.storage.BlockEntityStorage;
import com.zurrtum.create.client.flywheel.impl.visualization.storage.EntityStorage;
import dev.g1ee.hearthandheritage.client.mixin.timefreeze.LevelRendererAccessor;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenFlywheel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = VisualizationManagerImpl.class, remap = false)
abstract class VisualizationManagerImplMixin {
	@Shadow
	@Final
	private LevelAccessor level;

	@Shadow
	@Final
	private VisualManagerImpl<BlockEntity, BlockEntityStorage> blockEntities;

	@Shadow
	@Final
	private VisualManagerImpl<Entity, EntityStorage> entities;

	/** After the last tick's work is done and before this frame's starts, so nothing else is using the visuals. */
	@Inject(method = "beginFrame", at = @At(value = "INVOKE", target = "Lcom/zurrtum/create/client/flywheel/impl/task/Flag;lower()V", shift = At.Shift.AFTER))
	private void hearthAndHeritage$standStill(RenderContext context, CallbackInfo ci) {
		FrozenFlywheel.beforeFrame(level, blockEntities, entities, ((LevelRendererAccessor) context.renderer()).getTicks() + context.partialTick());
	}
}

package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.worldheart.WorldHeartRitual;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.blockentity.state.BeaconRenderState;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BeaconRenderer.class)
abstract class BeaconRendererMixin {
	private static final int BLACK = 0xFF000000;

	/** A dragon egg on the beacon turns the whole beam black, whatever glass is above it. */
	@Inject(method = "extract", at = @At("TAIL"))
	private static void hearthAndHeritage$blackBeam(BlockEntity blockEntity, BeaconRenderState state, float partialTicks, Vec3 cameraPosition, CallbackInfo ci) {
		if (!state.sections.isEmpty() && blockEntity instanceof BeaconBlockEntity && blockEntity.getLevel() != null
				&& WorldHeartRitual.hasEgg(blockEntity.getLevel(), blockEntity.getBlockPos())) {
			state.sections = state.sections.stream().map(section -> new BeaconRenderState.Section(BLACK, section.height())).toList();
		}
	}
}

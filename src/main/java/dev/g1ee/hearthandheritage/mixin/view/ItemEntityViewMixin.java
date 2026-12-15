package dev.g1ee.hearthandheritage.mixin.view;

import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeView;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** A read-only Artifice view never becomes a dropped item. */
@Mixin(ItemEntity.class)
abstract class ItemEntityViewMixin {
	@ModifyVariable(method = "setItem", at = @At("HEAD"), argsOnly = true)
	private ItemStack hh$noView(ItemStack stack) {
		return ArtificeView.materialize(stack);
	}
}

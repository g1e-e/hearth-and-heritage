package dev.g1ee.hearthandheritage.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import dev.g1ee.hearthandheritage.client.artifice.ClientVisualHand;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Third person (F5, the inventory preview): arm poses, use and swing animations follow the
 * logical main hand, but the item model in the hand is the real hotbar item. Only the local
 * Artifice user's logical main hand ever differs from the hotbar; for everyone else this is a no-op.
 */
@Mixin(ArmedEntityRenderState.class)
abstract class ArmedEntityRenderStateMixin {
	@WrapOperation(method = "extractArmedEntityRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForLiving(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/LivingEntity;)V"))
	private static void hh$modelFromHotbar(ItemModelResolver resolver, ItemStackRenderState state, ItemStack stack, ItemDisplayContext context, LivingEntity entity,
			Operation<Void> original) {
		original.call(resolver, state, ClientVisualHand.shownInArm(entity, stack, context), context, entity);
	}
}

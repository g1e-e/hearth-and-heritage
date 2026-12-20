package dev.g1ee.hearthandheritage.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import dev.g1ee.hearthandheritage.client.artifice.ClientVisualHand;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A spyglass used from Artifice: the model held up to the eye is the real hotbar item, like every other hand model. */
@Mixin(AvatarRenderer.class)
abstract class AvatarRendererMixin {
	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForLiving(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/LivingEntity;)V"))
	private void hh$headModelFromHotbar(ItemModelResolver resolver, ItemStackRenderState state, ItemStack stack, ItemDisplayContext context, LivingEntity entity,
			Operation<Void> original) {
		original.call(resolver, state, ClientVisualHand.shownForUse(entity, stack), context, entity);
	}
}

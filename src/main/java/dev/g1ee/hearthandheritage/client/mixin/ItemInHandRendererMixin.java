package dev.g1ee.hearthandheritage.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * First person while Artifice is on: the arm pose, use animation (bow draw, eating, shield,
 * crossbow charge, trident/spear, ...) and swing follow the logical main hand (the selected
 * Artifice stack), but the item model drawn in the hand is always the real hotbar item.
 *
 * <p>Falls back to drawing the hotbar item entirely (its own idle pose) when either stack is
 * empty (except an empty hotbar slot during an Artifice use: pose applied, nothing drawn) or either is a map: those use different arm rendering (bare arm, map hands) that can't
 * be split between two items.
 */
@Mixin(ItemInHandRenderer.class)
abstract class ItemInHandRendererMixin {
	@Unique
	private @Nullable ItemStack hh$posedStack;
	@Unique
	private @Nullable ItemStack hh$shownStack;

	/** The equip/lower animation tracks the real hotbar item, like any hotbar switch. */
	@WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$realMainHandForEquip(LocalPlayer player, Operation<ItemStack> original) {
		Artifice.enterVisual();
		try {
			return original.call(player);
		} finally {
			Artifice.exitVisual();
		}
	}

	@WrapOperation(method = "renderHandsWithItems", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderArmWithItem(Lnet/minecraft/client/player/AbstractClientPlayer;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V"))
	private void hh$poseFromLogical(ItemInHandRenderer self, AbstractClientPlayer player, float frameInterp, float xRot, InteractionHand hand, float attack,
			ItemStack shown, float inverseArmHeight, PoseStack poseStack, SubmitNodeCollector collector, int light, Operation<Void> original) {
		ItemStack logical = hand == InteractionHand.MAIN_HAND ? player.getMainHandItem() : shown;
		// Empty hotbar slot: idle and swinging show the bare arm as usual; while the Artifice item is
		// being used (trident raise, bow draw, eating, ...) the use pose is applied with nothing drawn.
		boolean posedEmptyHand = shown.isEmpty() && !logical.isEmpty() && player.isUsingItem() && player.getUsedItemHand() == hand
				&& !logical.has(DataComponents.MAP_ID);
		if (!posedEmptyHand && (logical == shown || logical.isEmpty() || shown.isEmpty() || logical.has(DataComponents.MAP_ID) || shown.has(DataComponents.MAP_ID))) {
			original.call(self, player, frameInterp, xRot, hand, attack, shown, inverseArmHeight, poseStack, collector, light);
			return;
		}
		this.hh$posedStack = logical;
		this.hh$shownStack = shown;
		try {
			original.call(self, player, frameInterp, xRot, hand, attack, logical, inverseArmHeight, poseStack, collector, light);
		} finally {
			this.hh$posedStack = null;
			this.hh$shownStack = null;
		}
	}

	@WrapOperation(method = "renderArmWithItem", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V"))
	private void hh$drawShown(ItemInHandRenderer self, LivingEntity mob, ItemStack stack, ItemDisplayContext type, PoseStack poseStack, SubmitNodeCollector collector, int light, Operation<Void> original) {
		ItemStack draw = this.hh$posedStack != null && stack == this.hh$posedStack && this.hh$shownStack != null ? this.hh$shownStack : stack;
		original.call(self, mob, draw, type, poseStack, collector, light);
	}
}

package dev.g1ee.hearthandheritage.client.artifice;

import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Picks the stack whose model is drawn in a hand: the real hotbar item in place of the logical
 * (Artifice) main hand. Only the local Artifice user's logical main hand differs from the hotbar.
 */
public final class ClientVisualHand {
	private ClientVisualHand() {
	}

	/** Third-person hand models: {@code context} says which arm is being resolved. */
	public static ItemStack shownInArm(LivingEntity entity, ItemStack stack, ItemDisplayContext context) {
		if (!(entity instanceof Player player)) {
			return stack;
		}
		HumanoidArm arm = context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND ? HumanoidArm.RIGHT
				: context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND ? HumanoidArm.LEFT : null;
		if (arm == null || arm != player.getMainArm()) {
			return stack;
		}
		ItemStack hotbar = player.getInventory().getSelectedItem();
		return player.getMainHandItem() == hotbar ? stack : hotbar;
	}

	/** The spyglass held to the eye while used from the main hand. */
	public static ItemStack shownForUse(LivingEntity entity, ItemStack stack) {
		if (!(entity instanceof Player player) || stack.isEmpty()) {
			return stack;
		}
		ItemStack hotbar = player.getInventory().getSelectedItem();
		return stack != hotbar && stack == player.getMainHandItem() ? hotbar : stack;
	}
}

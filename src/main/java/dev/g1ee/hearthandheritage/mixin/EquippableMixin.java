package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Right-click equipping from the Artifice slot hands the item over to the equipment slot (and the
 * old piece back to the Artifice slot), as before: a move, not a use-up, so it runs raw.
 */
@Mixin(Equippable.class)
abstract class EquippableMixin {
	@WrapMethod(method = "swapWithEquipmentSlot")
	private InteractionResult hh$equipHandOver(ItemStack inHand, Player player, Operation<InteractionResult> original) {
		Artifice.Frame frame = Artifice.ownerOf(inHand) == player ? Artifice.frame(player) : null;
		if (frame == null) {
			return original.call(inHand, player);
		}
		Artifice.markTransfer(frame);
		Artifice.enterRaw();
		try {
			return original.call(inHand, player);
		} finally {
			Artifice.exitRaw();
		}
	}
}

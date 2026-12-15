package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.server.commands.ItemCommands;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * {@code /item} reads entity slots in a visual section, so {@code weapon.mainhand} is the real
 * hotbar item there: {@code /item modify} edits the hotbar item and {@code /item replace ... from
 * entity} copies it. Reading the Artifice stack here would copy it into the hotbar or elsewhere
 * (a duplicate). Writes ({@code /item replace entity ... weapon.mainhand}) already go to the
 * hotbar slot; the vault is never written.
 */
@Mixin(ItemCommands.class)
abstract class ItemCommandsMixin {
	@WrapOperation(method = {"modifyEntityItem", "getItemInSlot"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/SlotAccess;get()Lnet/minecraft/world/item/ItemStack;"))
	private static ItemStack hh$realSlot(SlotAccess access, Operation<ItemStack> original) {
		Artifice.enterVisual();
		try {
			return original.call(access);
		} finally {
			Artifice.exitVisual();
		}
	}
}

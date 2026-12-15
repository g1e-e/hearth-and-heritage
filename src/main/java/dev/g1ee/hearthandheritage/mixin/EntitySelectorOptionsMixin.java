package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.commands.arguments.selector.options.EntitySelectorOptions;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The {@code nbt=} selector option builds its own SelectedItem: the logical main hand, as in {@link NbtPredicateMixin}. */
@Mixin(EntitySelectorOptions.class)
abstract class EntitySelectorOptionsMixin {
	@WrapOperation(method = "*", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;getSelectedItem()Lnet/minecraft/world/item/ItemStack;"))
	private static ItemStack hh$selectedItem(Inventory inventory, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(inventory);
		return inventory.player.getInventory() == inventory ? inventory.player.getMainHandItem() : real;
	}
}

package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.advancements.criterion.NbtPredicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * {@code SelectedItem} in entity NBT (used by {@code /data get entity}, NBT predicates and
 * {@code execute if entity @s[nbt=...]}) is the logical main hand: the selected Artifice stack
 * while Artifice is on. Players' NBT can't be written by commands, so this is read-only.
 */
@Mixin(NbtPredicate.class)
abstract class NbtPredicateMixin {
	@WrapOperation(method = "getEntityTagToCompare", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;getSelectedItem()Lnet/minecraft/world/item/ItemStack;"))
	private static ItemStack hh$selectedItem(Inventory inventory, Operation<ItemStack> original, @Local(argsOnly = true) Entity entity) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(inventory);
		return entity instanceof Player player && player.getInventory() == inventory ? player.getMainHandItem() : real;
	}
}

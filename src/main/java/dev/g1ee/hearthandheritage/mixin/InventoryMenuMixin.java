package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.kindling.ArtifactSlot;
import dev.g1ee.hearthandheritage.kindling.EquippedArtifacts;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The artifact slots at the end of the inventory menu. The client always has them (inactive without
 * the heritage) so it is ready whenever the server adds its own; the server adds them only for a
 * player who has the heritage, so everyone else's inventory stays exactly vanilla.
 */
@Mixin(InventoryMenu.class)
abstract class InventoryMenuMixin extends AbstractContainerMenu {
	private InventoryMenuMixin(@Nullable MenuType<?> type, int containerId) {
		super(type, containerId);
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void hearthAndHeritage$addArtifactSlots(Inventory inventory, boolean active, Player owner, CallbackInfo ci) {
		if (!active) { // "active" is true on the server
			ArtifactSlot.addTo((InventoryMenu) (Object) this, owner);
		}
	}

	/** Shift-clicking an artifact equips it when a slot is free, like armor. Out of a slot is already vanilla's default. */
	@Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$quickEquip(Player player, int slotIndex, CallbackInfoReturnable<ItemStack> cir) {
		int first = ArtifactSlot.firstIndex((InventoryMenu) (Object) this);
		if (first >= this.slots.size() || slotIndex < InventoryMenu.INV_SLOT_START || slotIndex >= InventoryMenu.SHIELD_SLOT) {
			return;
		}
		Slot slot = this.slots.get(slotIndex);
		ItemStack stack = slot.getItem();
		ItemStack before = stack.copy();
		if (!stack.isEmpty() && this.moveItemStackTo(stack, first, first + EquippedArtifacts.SIZE, false)) {
			if (stack.isEmpty()) {
				slot.setByPlayer(ItemStack.EMPTY, before);
			} else {
				slot.setChanged();
			}
			slot.onTake(player, stack);
			// Done: returning the item would make vanilla shift-click the rest of the stack away too.
			cir.setReturnValue(ItemStack.EMPTY);
		}
	}

	/** Double-clicking to gather a stack does not pull an equipped artifact out of its slot. */
	@Inject(method = "canTakeItemForPickAll", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$keepEquipped(ItemStack carried, Slot target, CallbackInfoReturnable<Boolean> cir) {
		if (target instanceof ArtifactSlot) {
			cir.setReturnValue(false);
		}
	}
}

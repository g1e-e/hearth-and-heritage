package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.player.Inventory;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.NonNullList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.jspecify.annotations.Nullable;

/** The Artifice slots only accept changes while the owner's own inventory click is processed. */
@Mixin(AbstractContainerMenu.class)
abstract class AbstractContainerMenuMixin {
	@Shadow
	@Final
	public NonNullList<Slot> slots;

	/**
	 * Shift-click (quickMoveStack) can never put items INTO an Artifice slot: every moveItemStackTo
	 * range is split around Artifice slots, so neither the merge pass nor the empty-slot pass can
	 * reach them, whatever range a menu (vanilla or modded) asks for. Moving items into Artifice is
	 * only possible by a deliberate click, drag or hotbar-key swap on the slot itself.
	 */
	/*
	 * Shift-click never moves items into Artifice slots: the original runs once per contiguous run of
	 * non-Artifice slots (or once, unchanged, when the range has no Artifice slot). Other mods' hooks
	 * on moveItemStackTo still run for every real move.
	 */
	@WrapMethod(method = "moveItemStackTo")
	private boolean hh$skipArtificeSlots(ItemStack stack, int start, int end, boolean backwards, Operation<Boolean> original) {
		int from = Math.max(0, start);
		int to = Math.min(end, this.slots.size());
		boolean touchesArtifice = false;
		for (int i = from; i < to; i++) {
			if (this.slots.get(i) instanceof ArtificeSlot) {
				touchesArtifice = true;
				break;
			}
		}
		if (!touchesArtifice) {
			return original.call(stack, start, end, backwards);
		}
		// Contiguous runs of non-Artifice slots, visited in the order the caller asked for.
		java.util.List<int[]> runs = new java.util.ArrayList<>();
		int runStart = -1;
		for (int i = from; i <= to; i++) {
			boolean usable = i < to && !(this.slots.get(i) instanceof ArtificeSlot);
			if (usable && runStart < 0) {
				runStart = i;
			} else if (!usable && runStart >= 0) {
				runs.add(new int[] {runStart, i});
				runStart = -1;
			}
		}
		if (backwards) {
			java.util.Collections.reverse(runs);
		}
		boolean changed = false;
		for (int[] run : runs) {
			if (stack.isEmpty()) {
				break;
			}
			changed |= original.call(stack, run[0], run[1], backwards);
		}
		return changed;
	}

	/*
	 * Intentional skip: a number-key SWAP on an oversized (pre-one-per-slot) Artifice stack is handled
	 * by hh$swapOversized so the extras are not duplicated; all other clicks call through.
	 */
	@WrapMethod(method = "clicked")
	private void hh$clicked(int slotId, int button, ContainerInput input, Player player, Operation<Void> original) {
		boolean scoped = Artifice.enterClick((AbstractContainerMenu) (Object) this, player);
		try {
			if (input == ContainerInput.SWAP && slotId >= 0 && slotId < this.slots.size()
					&& this.slots.get(slotId) instanceof ArtificeSlot artifice && ArtificeSlot.oversized(artifice.getItem())) {
				hh$swapOversized(artifice, button, player);
				return;
			}
			original.call(slotId, button, input, player);
		} finally {
			if (scoped) {
				Artifice.exitClick();
			}
		}
	}

	/**
	 * Number-key / offhand swap on an Artifice slot holding more than the item's normal max (both
	 * sides, so client prediction agrees). Vanilla would move the whole oversized stack into the
	 * hotbar; instead: empty hotbar slot = take one normal stack out; same item = top the Artifice
	 * stack up from the hotbar; different item = nothing (a swap would put an oversized stack in the
	 * inventory).
	 */
	private static void hh$swapOversized(ArtificeSlot slot, int button, Player player) {
		if ((button < 0 || button >= 9) && button != Inventory.SLOT_OFFHAND) {
			return;
		}
		if (!slot.mayPickup(player)) {
			return;
		}
		Inventory inventory = player.getInventory();
		ItemStack source = inventory.getItem(button);
		ItemStack target = slot.getItem();
		if (source.isEmpty()) {
			ItemStack taken = slot.safeTake(target.getMaxStackSize(), Integer.MAX_VALUE, player);
			inventory.setItem(button, taken);
		} else if (ItemStack.isSameItemSameComponents(source, target)) {
			inventory.setItem(button, slot.safeInsert(source));
		}
		slot.setChanged();
	}

	/** Drag spreading: an Artifice slot fills up to its own (big) limit, not the item's normal max. */
	@WrapOperation(method = "doClick", at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I", ordinal = 0))
	private int hh$dragArtificeLimit(int itemMax, int slotMax, Operation<Integer> original, @Local Slot slot) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		int min = original.call(itemMax, slotMax);
		return slot instanceof ArtificeSlot ? slotMax : min;
	}

	/** Double-click collect never pulls from Artifice slots (it can never put into them either). */
	@WrapOperation(method = "doClick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;canTakeItemForPickAll(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/inventory/Slot;)Z"))
	private boolean hh$noPickAllFromArtifice(AbstractContainerMenu menu, ItemStack carried, Slot target, Operation<Boolean> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		boolean canTake = original.call(menu, carried, target);
		return !(target instanceof ArtificeSlot) && canTake;
	}

	/**
	 * Clicking a different item onto an oversized Artifice stack: vanilla would swap and put the
	 * oversized stack on the cursor. Report "doesn't fit" so nothing happens.
	 */
	@WrapOperation(method = "doClick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/Slot;getMaxStackSize(Lnet/minecraft/world/item/ItemStack;)I", ordinal = 1))
	private int hh$noSwapOversizedOntoCursor(Slot slot, ItemStack carried, Operation<Integer> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		int max = original.call(slot, carried);
		return slot instanceof ArtificeSlot && ArtificeSlot.oversized(slot.getItem()) ? -1 : max;
	}

	/** Drag/merge eligibility uses the Artifice slot's own limit. */
	@ModifyReturnValue(method = "canItemQuickReplace", at = @At("RETURN"))
	private static boolean hh$artificeQuickReplace(boolean original, @Nullable Slot slot, ItemStack stack, boolean ignoreSize) {
		if (slot instanceof ArtificeSlot && slot.hasItem() && ItemStack.isSameItemSameComponents(stack, slot.getItem())) {
			return slot.getItem().getCount() + (ignoreSize ? 0 : stack.getCount()) <= slot.getMaxStackSize(stack);
		}
		return original;
	}
}

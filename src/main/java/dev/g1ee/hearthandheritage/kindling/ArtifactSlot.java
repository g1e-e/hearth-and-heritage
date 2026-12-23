package dev.g1ee.hearthandheritage.kindling;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * An artifact slot in the player's own inventory menu, so vanilla handles clicking, dragging, hotkeys
 * and shift-clicking it. It is drawn on the heritage panel, which positions and shows it.
 */
public final class ArtifactSlot extends Slot {
	private final Player player;
	/** Client only: whether the open screen is showing the heritage panel. */
	private boolean shown;

	private ArtifactSlot(Player player, int slot) {
		super(Kindling.equipped(player), slot, 0, 0);
		this.player = player;
	}

	/** Adds the slots to an inventory menu that does not have them yet. */
	public static void addTo(InventoryMenu menu, Player player) {
		if (firstIndex(menu) < menu.slots.size()) {
			return;
		}
		for (int i = 0; i < EquippedArtifacts.SIZE; i++) {
			((MenuSlotAdder) menu).hearthAndHeritage$addSlot(new ArtifactSlot(player, i));
		}
	}

	/** Menu index of the first artifact slot, or the number of slots when there are none. */
	public static int firstIndex(InventoryMenu menu) {
		for (int i = InventoryMenu.SHIELD_SLOT + 1; i < menu.slots.size(); i++) {
			if (menu.slots.get(i) instanceof ArtifactSlot) {
				return i;
			}
		}
		return menu.slots.size();
	}

	public void setShown(boolean shown) {
		this.shown = shown;
	}

	public boolean isUnlocked() {
		return getContainerSlot() < Kindling.unlockedSlots(player);
	}

	@Override
	public boolean isActive() {
		return isUnlocked() && (shown || !player.level().isClientSide());
	}

	@Override
	public boolean mayPlace(ItemStack stack) {
		return Kindling.canEquip(player, getContainerSlot(), stack);
	}

	/** Implemented on the menu by mixin: adding a slot is protected in vanilla. */
	public interface MenuSlotAdder {
		Slot hearthAndHeritage$addSlot(Slot slot);
	}
}

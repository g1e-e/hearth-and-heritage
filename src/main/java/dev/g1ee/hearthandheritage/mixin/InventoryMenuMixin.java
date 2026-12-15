package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Appends the Artifice slots (from menu index 46) to every player's inventory menu. The low priority
 * (applied before default-priority mixins, and before Trinkets' 500) makes this run first at the end of
 * the constructor, so other mods that append their own slots (Trinkets) come after the Artifice slots
 * instead of making the "46 slots so far" check fail.
 */
@Mixin(value = InventoryMenu.class, priority = 400)
abstract class InventoryMenuMixin extends AbstractContainerMenu {
	protected InventoryMenuMixin(@Nullable MenuType<?> menuType, int containerId) {
		super(menuType, containerId);
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void hh$addArtificeSlots(Inventory inventory, boolean active, Player owner, CallbackInfo ci) {
		ArtificeSlot.addTo((InventoryMenu) (Object) this, owner, this::addSlot);
	}

	@ModifyReturnValue(method = "canTakeItemForPickAll", at = @At("RETURN"))
	private boolean hh$noPickAll(boolean original, @Local(argsOnly = true) Slot target) {
		return original && !(target instanceof ArtificeSlot);
	}
}

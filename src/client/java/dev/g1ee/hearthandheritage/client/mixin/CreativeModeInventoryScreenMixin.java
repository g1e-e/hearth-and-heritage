package dev.g1ee.hearthandheritage.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.g1ee.hearthandheritage.kindling.ArtifactSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The creative inventory has no heritage panel, so it leaves the artifact slots alone. */
@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativeModeInventoryScreenMixin {
	/** Its inventory tab lays out every menu slot; this puts the artifact slots off screen, where it also puts the crafting ones. */
	@ModifyArg(method = "selectTab", index = 2, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen$SlotWrapper;<init>(Lnet/minecraft/world/inventory/Slot;III)V"))
	private int hearthAndHeritage$hideArtifactSlots(Slot target, int index, int x, int y) {
		return target instanceof ArtifactSlot ? -2000 : x;
	}

	/** Clearing the inventory only reaches the server for vanilla slots, so do not empty the others here either. */
	@ModifyExpressionValue(method = "slotClicked", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/core/NonNullList;size()I"))
	private int hearthAndHeritage$keepArtifacts(int size) {
		return Math.min(size, ArtifactSlot.firstIndex(Minecraft.getInstance().player.inventoryMenu));
	}
}

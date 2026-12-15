package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeServer;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeThrown;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The one class-specific hook: {@code ThrownTrident.tryPickup} has its own second
 * {@code Inventory.add} (the returning trident, when ordinary pickup is not allowed) besides the
 * {@code AbstractArrow} one, so that call site is wired to the same generic vault return.
 */
@Mixin(ThrownTrident.class)
abstract class ThrownTridentMixin {
	/*
	 * Intentional skip: a thrown Artifice item (legacy save data) goes back into its vault slot
	 * instead of the inventory. Only that case skips Inventory.add; every other pickup calls through.
	 */
	@WrapOperation(method = "tryPickup", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"))
	private boolean hh$returnToVault(Inventory inventory, ItemStack stack, Operation<Boolean> original, Player player) {
		ArtificeThrown thrown = (ArtificeThrown) this;
		if (thrown.hh$vaultSlot() >= 0 && player instanceof ServerPlayer serverPlayer
				&& ArtificeServer.returnThrown(serverPlayer, thrown.hh$vaultOwner(), thrown.hh$vaultSlot(), stack, true)) {
			return true;
		}
		return original.call(inventory, stack);
	}
}

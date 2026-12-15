package dev.g1ee.hearthandheritage.heritage.artifice.mixin;

import dev.g1ee.hhtest.foreign.ForeignCapture;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** GlitchCore-style capture redirects on Player (GameTest only). */
@Mixin(Player.class)
abstract class ForeignPlayerCaptureMixin {
	@Redirect(method = "attack", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getWeaponItem()Lnet/minecraft/world/item/ItemStack;", ordinal = 0))
	private ItemStack hhtest$captureWeapon(Player player) {
		return ForeignCapture.record(ForeignCapture.Site.ATTACK_WEAPON, player.getWeaponItem());
	}

	@Redirect(method = "interactOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;", ordinal = 0))
	private ItemStack hhtest$captureInteract(Player player, InteractionHand hand) {
		return ForeignCapture.record(ForeignCapture.Site.INTERACT_ON, player.getItemInHand(hand));
	}

	@Redirect(method = "getDestroySpeed", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;getSelectedItem()Lnet/minecraft/world/item/ItemStack;", ordinal = 0))
	private ItemStack hhtest$captureSpeed(Inventory inventory) {
		return ForeignCapture.record(ForeignCapture.Site.DESTROY_SPEED, inventory.getSelectedItem());
	}
}

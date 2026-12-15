package dev.g1ee.hearthandheritage.heritage.artifice.mixin;

import dev.g1ee.hhtest.foreign.ForeignCapture;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** GlitchCore-style capture redirects on ServerPlayerGameMode (GameTest only). */
@Mixin(ServerPlayerGameMode.class)
abstract class ForeignGameModeCaptureMixin {
	@Redirect(method = "useItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;", ordinal = 0))
	private ItemStack hhtest$captureUse(ServerPlayer player, InteractionHand hand) {
		return ForeignCapture.record(ForeignCapture.Site.USE_ITEM, player.getItemInHand(hand));
	}

	@Redirect(method = "useItemOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;", ordinal = 0))
	private ItemStack hhtest$captureUseOn(ServerPlayer player, InteractionHand hand) {
		return ForeignCapture.record(ForeignCapture.Site.USE_ITEM_ON, player.getItemInHand(hand));
	}

	@Redirect(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getMainHandItem()Lnet/minecraft/world/item/ItemStack;", ordinal = 0))
	private ItemStack hhtest$captureDestroy(ServerPlayer player) {
		return ForeignCapture.record(ForeignCapture.Site.DESTROY_BLOCK, player.getMainHandItem());
	}
}

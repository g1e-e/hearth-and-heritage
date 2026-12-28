package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.client.ember.ClientEmber;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps an Ember who holds the use key to place blocks from eating them in between. */
@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
	@Inject(method = "useItemOn", at = @At("RETURN"))
	private void hearthAndHeritage$usedOnBlock(LocalPlayer player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
		ClientEmber.onUsedOnBlock(cir.getReturnValue());
	}

	@Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$keepPlacing(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
		if (ClientEmber.ignoresUse(player, hand)) {
			cir.setReturnValue(InteractionResult.PASS);
		}
	}
}

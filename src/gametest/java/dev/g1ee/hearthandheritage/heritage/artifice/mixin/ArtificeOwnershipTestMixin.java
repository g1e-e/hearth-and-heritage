package dev.g1ee.hearthandheritage.heritage.artifice.mixin;

import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeTestHooks;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lets GameTests grant the unique Artifice-owner path without a production hook. */
@Mixin(targets = "dev.g1ee.hearthandheritage.heritage.artifice.ArtificeOwnership")
abstract class ArtificeOwnershipTestMixin {
	@Inject(method = "isOwner", at = @At("RETURN"), cancellable = true)
	private static void hearthAndHeritage$testOwners(Player player, CallbackInfoReturnable<Boolean> cir) {
		if (!cir.getReturnValueZ() && player != null && !(player instanceof FakePlayer) && ArtificeTestHooks.isTestOwner(player)) {
			cir.setReturnValue(true);
		}
	}
}

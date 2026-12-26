package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.kindling.KindlingServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class PlayerMixin {
	/** On both sides, so the client starts eating at once. */
	@Inject(method = "canEat", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$alwaysEat(boolean canAlwaysEat, CallbackInfoReturnable<Boolean> cir) {
		if (Kindling.canAlwaysEat((Player) (Object) this)) {
			cir.setReturnValue(true);
		}
	}

	/** Equipped artifacts drop on death exactly when the inventory does. */
	@Inject(method = "dropEquipment", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;dropAll()V"))
	private void hearthAndHeritage$dropArtifacts(ServerLevel level, CallbackInfo ci) {
		if ((Object) this instanceof ServerPlayer player) {
			KindlingServer.dropEquipped(player);
		}
	}
}

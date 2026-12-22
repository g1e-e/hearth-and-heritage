package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla re-sends a player's permission level whenever it changes (/op, /deop, join, reloads), so
 * operator changes are picked up here immediately instead of waiting for the once-a-second check.
 */
@Mixin(PlayerList.class)
abstract class PlayerListMixin {
	@Inject(method = "sendPlayerPermissionLevel(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("TAIL"))
	private void hearthAndHeritage$permissionsChanged(ServerPlayer player, CallbackInfo ci) {
		HeritageServer.onPermissionsChanged(player);
	}
}

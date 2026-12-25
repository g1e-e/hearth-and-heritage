package dev.g1ee.hearthandheritage.mixin.timefreeze;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Another player inside a box is frozen as well: they cannot move, look around, use, hit or drop anything. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerGamePacketListenerImplMixin {
	@Shadow
	public ServerPlayer player;
	@Shadow
	private boolean clientIsFloating;

	@WrapOperation(method = "tickPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;doTick()V"))
	private void hearthAndHeritage$frozenPlayer(ServerPlayer player, Operation<Void> original) {
		if (TimeFreeze.isFrozen(player)) {
			clientIsFloating = false; // hanging in the air is not flying
		} else {
			original.call(player);
		}
	}

	@Inject(method = {"handleMovePlayer", "handleMoveVehicle", "handlePlayerInput", "handlePlayerAction", "handleUseItemOn", "handleUseItem", "handleAnimate",
			"handlePlayerCommand", "handleAttack", "handleInteract", "handleContainerClick", "handleSetCarriedItem"},
			at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V", shift = At.Shift.AFTER),
			cancellable = true)
	private void hearthAndHeritage$frozenActions(CallbackInfo ci) {
		if (TimeFreeze.isFrozen(player)) {
			ci.cancel();
		}
	}
}

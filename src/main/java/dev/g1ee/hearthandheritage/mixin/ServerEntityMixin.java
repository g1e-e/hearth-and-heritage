package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeBroadcast;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

/**
 * What other players receive about an Artifice user: equipment is always the real hotbar item
 * (pairing reads it in a visual section; change broadcasts come from the visual equipment check),
 * and the "using item" entity flags of an Artifice use are cleared for everyone but the user,
 * so others never see a draw/eat/block animation that belongs to the Artifice item.
 */
@Mixin(ServerEntity.class)
abstract class ServerEntityMixin {
	@Shadow
	@Final
	private Entity entity;

	@WrapMethod(method = "sendPairingData")
	private void hh$pairing(ServerPlayer player, Consumer<Packet<ClientGamePacketListener>> broadcast, Operation<Void> original) {
		Consumer<Packet<ClientGamePacketListener>> out = broadcast;
		if (this.entity instanceof ServerPlayer owner && player != owner) {
			out = packet -> broadcast.accept(ArtificeBroadcast.forOthers(owner, packet));
		}
		Artifice.enterVisual();
		try {
			original.call(player, out);
		} finally {
			Artifice.exitVisual();
		}
	}

	@WrapOperation(method = "sendDirtyEntityData", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/level/ServerEntity$Synchronizer;sendToTrackingPlayersAndSelf(Lnet/minecraft/network/protocol/Packet;)V"))
	private void hh$dirtyData(ServerEntity.Synchronizer synchronizer, Packet<? super ClientGamePacketListener> packet, Operation<Void> original) {
		if (this.entity instanceof ServerPlayer owner) {
			Packet<? super ClientGamePacketListener> others = ArtificeBroadcast.forOthers(owner, packet);
			if (others != packet) {
				// The owner gets the real packet; others get the filtered one. This can't go through the
				// original call: the wrapped sendToTrackingPlayersAndSelf would also send the filtered packet
				// to the owner. sendToTrackingPlayers is exactly the "others" part of it (vanilla's
				// sendToTrackingPlayersAndSelf = sendToTrackingPlayers + send to self).
				owner.connection.send(packet);
				synchronizer.sendToTrackingPlayers(others);
				return;
			}
		}
		original.call(synchronizer, packet);
	}
}

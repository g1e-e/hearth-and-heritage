package dev.g1ee.hearthandheritage.client.mixin.create;

import com.zurrtum.create.infrastructure.packet.s2c.AddTrainPacket;
import com.zurrtum.create.infrastructure.packet.s2c.RemoveTrainPacket;
import com.zurrtum.create.infrastructure.packet.s2c.SignalEdgeGroupPacket;
import com.zurrtum.create.infrastructure.packet.s2c.TrackGraphRollCallPacket;
import com.zurrtum.create.infrastructure.packet.s2c.TrackGraphSyncPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Create Fly changes the client's track networks and trains on the network thread, while the game may be going
 * through them, which crashes it. Pulling up a railway sends many of these at once, so they wait for the game's thread.
 */
@Mixin({TrackGraphSyncPacket.class, TrackGraphRollCallPacket.class, SignalEdgeGroupPacket.class, AddTrainPacket.class, RemoveTrainPacket.class})
abstract class RailwayPacketsMixin {
	@Inject(method = "handle(Lnet/minecraft/network/protocol/game/ClientGamePacketListener;)V", at = @At("HEAD"))
	@SuppressWarnings("unchecked")
	private void hearthAndHeritage$onGameThread(ClientGamePacketListener listener, CallbackInfo info) {
		if (listener instanceof ClientPacketListener) {
			PacketUtils.ensureRunningOnSameThread((Packet<ClientGamePacketListener>) (Object) this, listener, Minecraft.getInstance().packetProcessor());
		}
	}
}

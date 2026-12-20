package dev.g1ee.hearthandheritage.platform;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.BiConsumer;

/**
 * Payload registration and sending (Fabric networking). Channels are optional: a client or server
 * without the mod can still connect, and sends are skipped when the other side lacks the channel.
 * Server handlers run on the server thread.
 */
public final class Net {
	private Net() {
	}

	/** Client to server, handled on the server thread with the sending player. */
	public static <T extends CustomPacketPayload> void serverbound(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec, BiConsumer<T, ServerPlayer> handler) {
		PayloadTypeRegistry.serverboundPlay().register(type, codec);
		ServerPlayNetworking.registerGlobalReceiver(type, (payload, context) -> handler.accept(payload, context.player()));
	}

	/** Server to client. The client handler is registered on the client (see ClientNet). */
	public static <T extends CustomPacketPayload> void clientbound(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
		PayloadTypeRegistry.clientboundPlay().register(type, codec);
	}

	/** Whether the player's client accepts this payload (it has the mod). */
	public static boolean canSend(ServerPlayer player, CustomPacketPayload.Type<?> type) {
		return player.connection != null && ServerPlayNetworking.canSend(player, type);
	}

	public static void send(ServerPlayer player, CustomPacketPayload payload) {
		ServerPlayNetworking.send(player, payload);
	}
}

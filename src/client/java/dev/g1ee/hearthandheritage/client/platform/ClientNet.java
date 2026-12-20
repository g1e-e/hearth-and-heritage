package dev.g1ee.hearthandheritage.client.platform;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.function.Consumer;

/** Client side of {@link dev.g1ee.hearthandheritage.platform.Net}: receivers (client thread) and sending. */
public final class ClientNet {
	private ClientNet() {
	}

	public static <T extends CustomPacketPayload> void receiver(CustomPacketPayload.Type<T> type, Consumer<T> handler) {
		ClientPlayNetworking.registerGlobalReceiver(type, (payload, context) -> handler.accept(payload));
	}

	/** Sends to the server when connected and the server has the channel (skipped otherwise, never throws). */
	public static void send(CustomPacketPayload payload) {
		if (ClientPlayNetworking.canSend(payload.type())) {
			ClientPlayNetworking.send(payload);
		}
	}
}

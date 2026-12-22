package dev.g1ee.hearthandheritage.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Sends to the server when it has the mod; skipped otherwise, never throws. */
public final class ClientNet {
	private ClientNet() {
	}

	public static void send(CustomPacketPayload payload) {
		if (ClientPlayNetworking.canSend(payload.type())) {
			ClientPlayNetworking.send(payload);
		}
	}
}

package dev.g1ee.hearthandheritage.client.platform;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Client side of {@link dev.g1ee.hearthandheritage.platform.Net}: receivers (client thread) and sending. */
public final class ClientNet {
	private static final List<Consumer<RegisterClientPayloadHandlersEvent>> RECEIVERS = new ArrayList<>();

	private ClientNet() {
	}

	public static <T extends CustomPacketPayload> void receiver(CustomPacketPayload.Type<T> type, Consumer<T> handler) {
		RECEIVERS.add(event -> event.register(type, (payload, context) -> handler.accept(payload)));
	}

	public static void onRegisterReceivers(RegisterClientPayloadHandlersEvent event) {
		for (Consumer<RegisterClientPayloadHandlersEvent> receiver : RECEIVERS) {
			receiver.accept(event);
		}
	}

	/** Sends to the server when connected and the server has the channel (as Fabric's send did, minus the throw). */
	public static void send(CustomPacketPayload payload) {
		var connection = Minecraft.getInstance().getConnection();
		if (connection != null && connection.hasChannel(payload.type().id())) {
			ClientPacketDistributor.sendToServer(payload);
		}
	}
}

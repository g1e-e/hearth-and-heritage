package dev.g1ee.hearthandheritage.platform;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Payload registration and sending. Payloads are declared during mod construction and registered on
 * {@link RegisterPayloadHandlersEvent}. They are optional channels, so (as before) a client or server
 * without the mod can still connect; sends are skipped when the other side lacks the channel.
 * Server handlers run on the server thread.
 */
public final class Net {
	private static final List<Consumer<PayloadRegistrar>> REGISTRATIONS = new ArrayList<>();

	private Net() {
	}

	/** Client to server, handled on the server thread with the sending player. */
	public static <T extends CustomPacketPayload> void serverbound(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec, BiConsumer<T, ServerPlayer> handler) {
		REGISTRATIONS.add(registrar -> registrar.playToServer(type, codec, (payload, context) -> {
			if (context.player() instanceof ServerPlayer player) {
				handler.accept(payload, player);
			}
		}));
	}

	/** Server to client. The client handler is registered on the client (see ClientNet). */
	public static <T extends CustomPacketPayload> void clientbound(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
		REGISTRATIONS.add(registrar -> registrar.playToClient(type, codec));
	}

	public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
		PayloadRegistrar registrar = event.registrar("1").optional();
		for (Consumer<PayloadRegistrar> registration : REGISTRATIONS) {
			registration.accept(registrar);
		}
	}

	/** Whether the player's client accepts this payload (it has the mod). */
	public static boolean canSend(ServerPlayer player, CustomPacketPayload.Type<?> type) {
		return player.connection != null && player.connection.hasChannel(type.id());
	}

	public static void send(ServerPlayer player, CustomPacketPayload payload) {
		PacketDistributor.sendToPlayer(player, payload);
	}
}

package dev.g1ee.hearthandheritage.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.util.function.BiConsumer;

/**
 * Registers every payload and the server-side receivers. Channels are optional: a vanilla client can
 * still join, and sends to it are skipped. Handlers run on the server thread.
 */
public final class ModNetworking {
	private ModNetworking() {
	}

	public static void init() {
		PayloadTypeRegistry.clientboundPlay().register(HeritageSyncPayload.TYPE, HeritageSyncPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(AbilityStatePayload.TYPE, AbilityStatePayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(KindlingSyncPayload.TYPE, KindlingSyncPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(FreezeBoxPayload.TYPE, FreezeBoxPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ContraptionBlocksTakenPayload.TYPE, ContraptionBlocksTakenPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(FlightPayload.TYPE, FlightPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(SwappedPayload.TYPE, SwappedPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(FreezeAimPayload.TYPE, FreezeAimPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(KindlingRevertPayload.TYPE, KindlingRevertPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(HeritageChoosePayload.TYPE, HeritageChoosePayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(AbilityButtonPayload.TYPE, AbilityButtonPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(AwakeningSelectPayload.TYPE, AwakeningSelectPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(AwakeningInputPayload.TYPE, AwakeningInputPayload.CODEC);
	}

	public static void onHeritageChoose(BiConsumer<ServerPlayer, @Nullable Identifier> handler) {
		ServerPlayNetworking.registerGlobalReceiver(HeritageChoosePayload.TYPE,
				(payload, context) -> handler.accept(context.player(), payload.heritage().orElse(null)));
	}

	public static <T extends CustomPacketPayload> void receive(CustomPacketPayload.Type<T> type, BiConsumer<ServerPlayer, T> handler) {
		ServerPlayNetworking.registerGlobalReceiver(type, (payload, context) -> handler.accept(context.player(), payload));
	}

	/** Sends when the player's client has the mod; skipped otherwise. */
	public static void send(ServerPlayer player, CustomPacketPayload payload) {
		if (player.connection != null && ServerPlayNetworking.canSend(player, payload.type())) {
			ServerPlayNetworking.send(player, payload);
		}
	}
}

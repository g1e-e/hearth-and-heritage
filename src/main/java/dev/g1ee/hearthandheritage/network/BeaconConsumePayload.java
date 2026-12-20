package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Server to client: an orbiting item that was just used up flies from {@code from} to the player's hand and vanishes. */
public record BeaconConsumePayload(ItemStack stack, Vec3 from, Vec3 to, int ticks) implements CustomPacketPayload {
	public static final Type<BeaconConsumePayload> TYPE = new Type<>(HearthAndHeritage.id("beacon_consume"));
	public static final StreamCodec<RegistryFriendlyByteBuf, BeaconConsumePayload> CODEC = StreamCodec.composite(
			ItemStack.STREAM_CODEC, BeaconConsumePayload::stack,
			Vec3.STREAM_CODEC, BeaconConsumePayload::from,
			Vec3.STREAM_CODEC, BeaconConsumePayload::to,
			ByteBufCodecs.VAR_INT, BeaconConsumePayload::ticks,
			BeaconConsumePayload::new);

	/** Copies the stack, so the payload never shares a mutable stack with the server. */
	public BeaconConsumePayload {
		stack = stack.copy();
	}

	@Override
	public Type<BeaconConsumePayload> type() {
		return TYPE;
	}
}

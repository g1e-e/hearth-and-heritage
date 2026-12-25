package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

/**
 * Client to server: where the player's first-person camera is, from their feet. Only the client knows when a
 * mod moves it. The server does not use it if it is not near the player's eyes.
 */
public record GrabCameraPayload(Vec3 offset) implements CustomPacketPayload {
	public static final Type<GrabCameraPayload> TYPE = new Type<>(HearthAndHeritage.id("grab_camera"));
	public static final StreamCodec<RegistryFriendlyByteBuf, GrabCameraPayload> CODEC = StreamCodec.composite(
			Vec3.STREAM_CODEC, GrabCameraPayload::offset,
			GrabCameraPayload::new
	);

	@Override
	public Type<GrabCameraPayload> type() {
		return TYPE;
	}
}

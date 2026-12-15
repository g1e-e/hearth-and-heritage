package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

/**
 * Client to server: an Artifice ability that needs the client's real camera (eye position and look
 * direction, so height-changing mods are respected). Only an intent: the server checks ownership,
 * that Artifice is on, the selected item, and that the camera is close to the player's own eye.
 *
 * @param action {@link #LINE_START} (right click pressed), {@link #LINE_HOLD} (every tick while held),
 *               or {@link #LINE_STOP} (released)
 * @param eye    the client's camera position
 * @param look   the client's look direction
 */
public record ArtificeCameraPayload(int action, Vec3 eye, Vec3 look) implements CustomPacketPayload {
	public static final int LINE_START = 0;
	public static final int LINE_HOLD = 1;
	public static final int LINE_STOP = 2;

	public static final Type<ArtificeCameraPayload> TYPE = new Type<>(HearthAndHeritage.id("artifice_camera"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ArtificeCameraPayload> CODEC = StreamCodec.of(
			(buf, payload) -> {
				ByteBufCodecs.VAR_INT.encode(buf, payload.action());
				writeVec(buf, payload.eye());
				writeVec(buf, payload.look());
			},
			buf -> new ArtificeCameraPayload(ByteBufCodecs.VAR_INT.decode(buf), readVec(buf), readVec(buf))
	);

	private static void writeVec(RegistryFriendlyByteBuf buf, Vec3 vec) {
		buf.writeDouble(vec.x);
		buf.writeDouble(vec.y);
		buf.writeDouble(vec.z);
	}

	private static Vec3 readVec(RegistryFriendlyByteBuf buf) {
		return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}

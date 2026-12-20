package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

/**
 * Server to client: orbiter {@code orbiterId} of the player {@code ownerId} leaves its slot at server game
 * time {@code start}, flies to the target for {@code out} ticks, stays {@code hold} ticks and returns to its
 * (moving) slot for {@code back} ticks. {@code kind}: 0 intercept (world point), 1 shield (point relative to
 * the owner's centre), 2 attack (entity {@code targetId}, else the world point). The whole flight is a
 * function of time, so it is smooth on the client and needs no further packets.
 */
public record BeaconTaskPayload(int ownerId, long orbiterId, int kind, long start, int out, int hold, int back,
		Vec3 point, int targetId) implements CustomPacketPayload {
	public static final Type<BeaconTaskPayload> TYPE = new Type<>(HearthAndHeritage.id("beacon_task"));
	public static final StreamCodec<RegistryFriendlyByteBuf, BeaconTaskPayload> CODEC = StreamCodec.of(
			(buf, p) -> {
				ByteBufCodecs.VAR_INT.encode(buf, p.ownerId);
				ByteBufCodecs.VAR_LONG.encode(buf, p.orbiterId);
				ByteBufCodecs.VAR_INT.encode(buf, p.kind);
				ByteBufCodecs.VAR_LONG.encode(buf, p.start);
				ByteBufCodecs.VAR_INT.encode(buf, p.out);
				ByteBufCodecs.VAR_INT.encode(buf, p.hold);
				ByteBufCodecs.VAR_INT.encode(buf, p.back);
				Vec3.STREAM_CODEC.encode(buf, p.point);
				ByteBufCodecs.VAR_INT.encode(buf, p.targetId);
			},
			buf -> new BeaconTaskPayload(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_LONG.decode(buf),
					ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_LONG.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
					ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), Vec3.STREAM_CODEC.decode(buf),
					ByteBufCodecs.VAR_INT.decode(buf)));

	@Override
	public Type<BeaconTaskPayload> type() {
		return TYPE;
	}
}

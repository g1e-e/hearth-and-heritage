package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbits;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client: a player's beacon orbit state (loop seeds, spin angles at a tick, orbiters), sent
 * to that player and everyone tracking them when it changes, when tracking starts, and periodically.
 * Clients integrate the spin themselves between snapshots. Empty loops = the player has no orbiters.
 */
public record BeaconOrbitPayload(int entityId, BeaconOrbits orbits) implements CustomPacketPayload {
	public static final Type<BeaconOrbitPayload> TYPE = new Type<>(HearthAndHeritage.id("beacon_orbits"));
	public static final StreamCodec<RegistryFriendlyByteBuf, BeaconOrbitPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, BeaconOrbitPayload::entityId,
			BeaconOrbits.STREAM_CODEC, BeaconOrbitPayload::orbits,
			BeaconOrbitPayload::new);

	/** Never carries the live store: always an independent snapshot taken on the server thread. */
	public BeaconOrbitPayload {
		orbits = orbits.snapshot();
	}

	@Override
	public Type<BeaconOrbitPayload> type() {
		return TYPE;
	}
}

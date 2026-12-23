package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Server to client: the receiving player's attunement. The equipped artifacts are not in here; they
 * are ordinary inventory slots, which vanilla syncs.
 *
 * @param attuned  the artifact they are attuned to, if any
 * @param progress how attuned they are to each artifact, from 0 to 1
 */
public record KindlingSyncPayload(Optional<Identifier> attuned, Map<Identifier, Float> progress) implements CustomPacketPayload {
	public static final Type<KindlingSyncPayload> TYPE = new Type<>(HearthAndHeritage.id("kindling_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, KindlingSyncPayload> CODEC = StreamCodec.composite(
			Identifier.STREAM_CODEC.apply(ByteBufCodecs::optional), KindlingSyncPayload::attuned,
			ByteBufCodecs.map(HashMap::new, Identifier.STREAM_CODEC, ByteBufCodecs.FLOAT), KindlingSyncPayload::progress,
			KindlingSyncPayload::new
	);

	public KindlingSyncPayload {
		progress = Map.copyOf(progress);
	}

	@Override
	public Type<KindlingSyncPayload> type() {
		return TYPE;
	}
}

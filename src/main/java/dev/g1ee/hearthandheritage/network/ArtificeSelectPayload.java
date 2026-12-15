package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client to server: the owner selected an Artifice slot. The server validates ownership and range. */
public record ArtificeSelectPayload(int slot) implements CustomPacketPayload {
	public static final Type<ArtificeSelectPayload> TYPE = new Type<>(HearthAndHeritage.id("artifice_select"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ArtificeSelectPayload> CODEC =
			ByteBufCodecs.VAR_INT.map(ArtificeSelectPayload::new, ArtificeSelectPayload::slot).cast();

	@Override
	public Type<ArtificeSelectPayload> type() {
		return TYPE;
	}
}

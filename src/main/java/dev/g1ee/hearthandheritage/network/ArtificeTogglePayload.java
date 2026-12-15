package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client to server: the owner pressed Activate Ability. The server validates ownership. */
public record ArtificeTogglePayload(boolean active) implements CustomPacketPayload {
	public static final Type<ArtificeTogglePayload> TYPE = new Type<>(HearthAndHeritage.id("artifice_toggle"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ArtificeTogglePayload> CODEC =
			ByteBufCodecs.BOOL.map(ArtificeTogglePayload::new, ArtificeTogglePayload::active).cast();

	@Override
	public Type<ArtificeTogglePayload> type() {
		return TYPE;
	}
}

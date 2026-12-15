package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.Optional;

/**
 * Client to server: an operator picked a heritage in the heritage menu (empty = back to the chooser).
 * The server checks operator permission and that the heritage is registered and choosable.
 */
public record HeritageChoosePayload(Optional<Identifier> heritage) implements CustomPacketPayload {
	public static final Type<HeritageChoosePayload> TYPE = new Type<>(HearthAndHeritage.id("heritage_choose"));
	public static final StreamCodec<RegistryFriendlyByteBuf, HeritageChoosePayload> CODEC =
			Identifier.STREAM_CODEC.apply(ByteBufCodecs::optional).map(HeritageChoosePayload::new, HeritageChoosePayload::heritage).cast();

	@Override
	public Type<HeritageChoosePayload> type() {
		return TYPE;
	}
}

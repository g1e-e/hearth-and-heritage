package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client to server: The Hearth confirmed giving up their attunement. */
public record KindlingRevertPayload() implements CustomPacketPayload {
	public static final KindlingRevertPayload INSTANCE = new KindlingRevertPayload();
	public static final Type<KindlingRevertPayload> TYPE = new Type<>(HearthAndHeritage.id("kindling_revert"));
	public static final StreamCodec<RegistryFriendlyByteBuf, KindlingRevertPayload> CODEC = StreamCodec.unit(INSTANCE);

	@Override
	public Type<KindlingRevertPayload> type() {
		return TYPE;
	}
}

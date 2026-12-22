package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client to server: the ability button was pressed. The server decides what that does. */
public record AbilityButtonPayload() implements CustomPacketPayload {
	public static final AbilityButtonPayload INSTANCE = new AbilityButtonPayload();
	public static final Type<AbilityButtonPayload> TYPE = new Type<>(HearthAndHeritage.id("ability_button"));
	public static final StreamCodec<RegistryFriendlyByteBuf, AbilityButtonPayload> CODEC = StreamCodec.unit(INSTANCE);

	@Override
	public Type<AbilityButtonPayload> type() {
		return TYPE;
	}
}

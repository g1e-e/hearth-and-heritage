package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client to server: the ability button was pressed or let go. The server decides what that does. */
public record AbilityButtonPayload(boolean pressed) implements CustomPacketPayload {
	public static final Type<AbilityButtonPayload> TYPE = new Type<>(HearthAndHeritage.id("ability_button"));
	public static final StreamCodec<RegistryFriendlyByteBuf, AbilityButtonPayload> CODEC =
			ByteBufCodecs.BOOL.map(AbilityButtonPayload::new, AbilityButtonPayload::pressed).cast();

	@Override
	public Type<AbilityButtonPayload> type() {
		return TYPE;
	}
}

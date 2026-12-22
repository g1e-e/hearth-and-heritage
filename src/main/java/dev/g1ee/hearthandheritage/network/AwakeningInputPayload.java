package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.input.InputButton;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client to server: a click the client took over for an awakening skill was pressed or released.
 * The server re-checks everything (selected slot, conditions, cooldown) before firing.
 *
 * @param slot       the awakening slot the client had selected
 * @param pressed    true on press, false on release
 * @param clientKeys bit set of {@link dev.g1ee.hearthandheritage.ability.input.ClientKey}
 */
public record AwakeningInputPayload(int slot, InputButton button, boolean pressed, int clientKeys) implements CustomPacketPayload {
	public static final Type<AwakeningInputPayload> TYPE = new Type<>(HearthAndHeritage.id("awakening_input"));
	private static final StreamCodec<io.netty.buffer.ByteBuf, InputButton> BUTTON_CODEC =
			ByteBufCodecs.idMapper(i -> InputButton.values()[Math.floorMod(i, InputButton.values().length)], InputButton::ordinal);
	public static final StreamCodec<RegistryFriendlyByteBuf, AwakeningInputPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, AwakeningInputPayload::slot,
			BUTTON_CODEC, AwakeningInputPayload::button,
			ByteBufCodecs.BOOL, AwakeningInputPayload::pressed,
			ByteBufCodecs.VAR_INT, AwakeningInputPayload::clientKeys,
			AwakeningInputPayload::new
	);

	@Override
	public Type<AwakeningInputPayload> type() {
		return TYPE;
	}
}

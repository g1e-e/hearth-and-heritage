package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client: the receiving Ember's fuel. The client counts it down by itself in between.
 *
 * @param ticks how long it still burns, 0 when only the spark is left
 * @param full  how much there was after the last thing they ate, for drawing the gauge
 * @param soul  ticks towards becoming a Soul Ember, see {@code SoulEmber.EVOLVE_TICKS}
 */
public record EmberFuelPayload(int ticks, int full, int soul) implements CustomPacketPayload {
	public static final Type<EmberFuelPayload> TYPE = new Type<>(HearthAndHeritage.id("ember_fuel"));
	public static final StreamCodec<ByteBuf, EmberFuelPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, EmberFuelPayload::ticks,
			ByteBufCodecs.VAR_INT, EmberFuelPayload::full,
			ByteBufCodecs.VAR_INT, EmberFuelPayload::soul,
			EmberFuelPayload::new);

	@Override
	public Type<EmberFuelPayload> type() {
		return TYPE;
	}
}

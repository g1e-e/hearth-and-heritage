package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server to client: an orbiting block flies from {@code from} to the block position {@code target}
 * over {@code ticks} ticks (the server places the real block when it arrives).
 */
public record BeaconFlightPayload(BlockState state, Vec3 from, BlockPos target, int ticks) implements CustomPacketPayload {
	public static final Type<BeaconFlightPayload> TYPE = new Type<>(HearthAndHeritage.id("beacon_flight"));
	public static final StreamCodec<RegistryFriendlyByteBuf, BeaconFlightPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY), BeaconFlightPayload::state,
			Vec3.STREAM_CODEC, BeaconFlightPayload::from,
			BlockPos.STREAM_CODEC, BeaconFlightPayload::target,
			ByteBufCodecs.VAR_INT, BeaconFlightPayload::ticks,
			BeaconFlightPayload::new);

	@Override
	public Type<BeaconFlightPayload> type() {
		return TYPE;
	}
}

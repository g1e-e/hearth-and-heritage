package dev.g1ee.hearthandheritage.network;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * The player's two beacon toggles: {@code destruction} (the block line breaks blocks in its way) and
 * {@code pickUpItems} (left click may take hotbar items). Client to server: the settings the player asks
 * for (accepted only while the beacon is the selected Artifice item). Server to client: the
 * authoritative settings, sent on join, respawn, dimension change and every change.
 */
public record BeaconSettingsPayload(boolean destruction, boolean pickUpItems) implements CustomPacketPayload {
	public static final Type<BeaconSettingsPayload> TYPE = new Type<>(HearthAndHeritage.id("beacon_settings"));
	public static final StreamCodec<RegistryFriendlyByteBuf, BeaconSettingsPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, BeaconSettingsPayload::destruction,
			ByteBufCodecs.BOOL, BeaconSettingsPayload::pickUpItems,
			BeaconSettingsPayload::new);

	@Override
	public Type<BeaconSettingsPayload> type() {
		return TYPE;
	}
}

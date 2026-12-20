package dev.g1ee.hearthandheritage.heritage.artifice;

import com.mojang.serialization.Codec;
import dev.g1ee.hearthandheritage.network.BeaconSettingsPayload;
import dev.g1ee.hearthandheritage.platform.Net;
import dev.g1ee.hearthandheritage.platform.PlayerData;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

/**
 * The per-player beacon toggles, saved with the player (kept on death), server-authoritative, changed
 * from buttons in the inventory screen while the beacon is the selected Artifice item. Both default OFF.
 * <ul>
 *   <li><b>Destruction</b>: the block line ({@link ArtificeLineAbility}) breaks the solid blocks in its way
 *       and drops them; off, it slides along them.</li>
 *   <li><b>Pick up items</b>: left click may take one item from a random magnetic hotbar stack when no
 *       magnetic block is looked at; off, left click only picks up blocks.</li>
 * </ul>
 */
public final class BeaconSettings {
	private static final PlayerData.Key<Boolean> DESTRUCTION = PlayerData.persistent("destruction_mode", Codec.BOOL, null);
	private static final PlayerData.Key<Boolean> PICK_UP_ITEMS = PlayerData.persistent("lodestone_pick_up_items", Codec.BOOL, null);

	private static boolean initialized;

	private BeaconSettings() {
	}

	static synchronized void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		Net.clientbound(BeaconSettingsPayload.TYPE, BeaconSettingsPayload.CODEC);
		Net.serverbound(BeaconSettingsPayload.TYPE, BeaconSettingsPayload.CODEC, (payload, player) -> {
			// Only the owner, only while the beacon is the selected Artifice item.
			if (ArtificeServer.selectedHolds(player, Items.BEACON)) {
				DESTRUCTION.set(player, payload.destruction());
				PICK_UP_ITEMS.set(player, payload.pickUpItems());
			}
			send(player);
		});
		ServerPlayerEvents.JOIN.register(BeaconSettings::send);
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> send(newPlayer));
		ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> send(player));
	}

	/** Whether the player's block line breaks blocks (default false). */
	public static boolean isDestruction(ServerPlayer player) {
		return Boolean.TRUE.equals(DESTRUCTION.get(player));
	}

	/** Whether left click may take hotbar items (default false). */
	public static boolean isPickUpItems(ServerPlayer player) {
		return Boolean.TRUE.equals(PICK_UP_ITEMS.get(player));
	}

	private static void send(ServerPlayer player) {
		if (Net.canSend(player, BeaconSettingsPayload.TYPE)) {
			Net.send(player, new BeaconSettingsPayload(isDestruction(player), isPickUpItems(player)));
		}
	}
}

package dev.g1ee.hearthandheritage.client.artifice;

import dev.g1ee.hearthandheritage.client.platform.ClientNet;
import dev.g1ee.hearthandheritage.network.BeaconSettingsPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.world.item.Items;

/** Client mirror of the server's beacon toggles (destruction, pick up items) and the requests to change them. */
public final class ClientBeaconSettings {
	private static boolean destruction;
	private static boolean pickUpItems;

	private ClientBeaconSettings() {
	}

	public static void init() {
		ClientNet.receiver(BeaconSettingsPayload.TYPE, payload -> {
			destruction = payload.destruction();
			pickUpItems = payload.pickUpItems();
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			destruction = false;
			pickUpItems = false;
		});
	}

	public static boolean destruction() {
		return destruction;
	}

	public static boolean pickUpItems() {
		return pickUpItems;
	}

	/** Asks the server to flip a toggle; the displayed value changes when the server answers. */
	public static void toggleDestruction() {
		ClientNet.send(new BeaconSettingsPayload(!destruction, pickUpItems));
	}

	public static void togglePickUpItems() {
		ClientNet.send(new BeaconSettingsPayload(destruction, !pickUpItems));
	}

	/** Whether the local player owns Artifice and the selected Artifice slot holds the beacon. */
	public static boolean beaconSelected() {
		return ClientArtifice.isLocalOwner() && ClientArtifice.displayStack(ClientArtifice.selectedSlot()).is(Items.BEACON);
	}
}

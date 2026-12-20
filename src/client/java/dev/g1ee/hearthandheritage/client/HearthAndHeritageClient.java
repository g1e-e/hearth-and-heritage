package dev.g1ee.hearthandheritage.client;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.artifice.ClientArtifice;
import dev.g1ee.hearthandheritage.client.artifice.ClientArtificeEffects;
import dev.g1ee.hearthandheritage.client.artifice.ClientBeaconOrbits;
import dev.g1ee.hearthandheritage.client.artifice.ClientBeaconSettings;
import net.fabricmc.api.ClientModInitializer;

/** Client entrypoint. */
public class HearthAndHeritageClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientArtifice.init();
		ClientArtificeEffects.init();
		ClientBeaconOrbits.init();
		ClientBeaconSettings.init();
		HearthAndHeritage.LOGGER.info("Hearth & Heritage client initialized.");
	}
}

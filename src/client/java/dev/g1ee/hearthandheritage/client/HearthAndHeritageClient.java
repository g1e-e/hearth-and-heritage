package dev.g1ee.hearthandheritage.client;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.fabricmc.api.ClientModInitializer;

public class HearthAndHeritageClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		HearthAndHeritage.LOGGER.info("Hearth & Heritage client initialized.");
	}
}

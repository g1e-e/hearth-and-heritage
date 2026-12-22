package dev.g1ee.hearthandheritage.client;

import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritage;
import net.fabricmc.api.ClientModInitializer;

public class HearthAndHeritageClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientHeritage.init();
		ClientAbilities.init();
	}
}

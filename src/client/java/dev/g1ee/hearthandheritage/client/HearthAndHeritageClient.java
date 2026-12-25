package dev.g1ee.hearthandheritage.client;

import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritage;
import dev.g1ee.hearthandheritage.client.kindling.ClientKindling;
import dev.g1ee.hearthandheritage.client.worldheart.FlyingBlocks;
import dev.g1ee.hearthandheritage.client.worldheart.GrabCamera;
import net.fabricmc.api.ClientModInitializer;

public class HearthAndHeritageClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientHeritage.init();
		ClientAbilities.init();
		ClientKindling.init();
		FlyingBlocks.init();
		GrabCamera.init();
	}
}

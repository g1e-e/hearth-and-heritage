package dev.g1ee.hearthandheritage.client;

import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.ember.ClientEmber;
import dev.g1ee.hearthandheritage.client.heritage.ClientHeritage;
import dev.g1ee.hearthandheritage.client.kindling.ClientKindling;
import dev.g1ee.hearthandheritage.client.compat.SableClientSupport;
import dev.g1ee.hearthandheritage.client.timefreeze.ClientFreeze;
import dev.g1ee.hearthandheritage.compat.Compat;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.fabricmc.api.ClientModInitializer;

public class HearthAndHeritageClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientHeritage.init();
		ClientAbilities.init();
		ClientKindling.init();
		ClientEmber.init();
		ClientFreeze.init();
		if (Compat.SABLE) {
			TimeFreeze.SUPPORT.add(new SableClientSupport());
		}
	}
}

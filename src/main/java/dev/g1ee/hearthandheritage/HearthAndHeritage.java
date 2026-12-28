package dev.g1ee.hearthandheritage;

import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import dev.g1ee.hearthandheritage.compat.Compat;
import dev.g1ee.hearthandheritage.ember.Ember;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import dev.g1ee.hearthandheritage.worldheart.WorldHeart;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class HearthAndHeritage implements ModInitializer {
	public static final String MOD_ID = "hearth_and_heritage";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		HearthConfig.load();
		ModNetworking.init();
		HeritageServer.init();
		AbilityServer.init();
		Kindling.init();
		WorldHeart.init();
		Ember.init();
		Compat.init();
		LOGGER.info("Hearth & Heritage initialized.");
	}

	/** For the hooks that only the GameTests may use. */
	public static void requireDevelopment() {
		if (!FabricLoader.getInstance().isDevelopmentEnvironment()) {
			throw new IllegalStateException("Test hook used outside development");
		}
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}

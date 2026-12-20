package dev.g1ee.hearthandheritage;

import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeServer;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class HearthAndHeritage implements ModInitializer {
	public static final String MOD_ID = "hearth_and_heritage";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// Artifice first: its join listener decides the (dev) owner before heritages are assigned.
		ArtificeServer.init();
		HeritageServer.init();
		LOGGER.info("Hearth & Heritage initialized.");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}

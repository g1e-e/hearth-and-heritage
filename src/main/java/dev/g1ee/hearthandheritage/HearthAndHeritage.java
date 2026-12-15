package dev.g1ee.hearthandheritage;

import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeServer;
import dev.g1ee.hearthandheritage.platform.ModRegistries;
import dev.g1ee.hearthandheritage.platform.Net;
import dev.g1ee.hearthandheritage.platform.PlayerData;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(HearthAndHeritage.MOD_ID)
public class HearthAndHeritage {
	public static final String MOD_ID = "hearth_and_heritage";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public HearthAndHeritage(IEventBus modBus) {
		// Artifice first: its login listener decides the (dev) owner before heritages are assigned.
		ArtificeServer.init();
		HeritageServer.init();
		// After the inits: they declare their attachments and payloads.
		ModRegistries.register(modBus);
		PlayerData.register(modBus);
		modBus.addListener(Net::onRegisterPayloads);
		LOGGER.info("Hearth & Heritage initialized.");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}

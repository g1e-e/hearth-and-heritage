package dev.g1ee.hearthandheritage.client;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.artifice.ClientArtifice;
import dev.g1ee.hearthandheritage.client.artifice.ClientArtificeEffects;
import dev.g1ee.hearthandheritage.client.platform.ClientNet;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/** Client entrypoint (client dist only). */
@Mod(value = HearthAndHeritage.MOD_ID, dist = Dist.CLIENT)
public class HearthAndHeritageClient {
	public HearthAndHeritageClient(IEventBus modBus) {
		ClientArtifice.init(modBus);
		ClientArtificeEffects.init();
		modBus.addListener(ClientNet::onRegisterReceivers);
		HearthAndHeritage.LOGGER.info("Hearth & Heritage client initialized.");
	}
}

package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.compat.Compat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;

/** The tests with optional mods, each only when its mod is there. */
public final class ClientCompatTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (FabricLoader.getInstance().isModLoaded("iris")) {
			ShadersGrabTest.run(context);
			return;
		}
		if (Compat.CREATE) {
			CreateGrabTest.run(context);
		}
		if (Compat.SABLE) {
			SableGrabTest.run(context);
		}
	}
}

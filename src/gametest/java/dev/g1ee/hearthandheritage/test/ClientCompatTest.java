package dev.g1ee.hearthandheritage.test;

import dev.g1ee.hearthandheritage.compat.MovingBlocks;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** The tests with optional mods, each only when its mod is there. */
public final class ClientCompatTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (MovingBlocks.CREATE) {
			CreateGrabTest.run(context);
		}
		if (MovingBlocks.SABLE) {
			SableGrabTest.run(context);
		}
	}
}

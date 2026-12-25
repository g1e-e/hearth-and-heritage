package dev.g1ee.hearthandheritage.client.flight;

import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;

/** Only to be used when Sodium is there. */
final class SodiumTerrain {
	private SodiumTerrain() {
	}

	static boolean isDone() {
		SodiumWorldRenderer renderer = SodiumWorldRenderer.instanceNullable();
		return renderer == null || renderer.isTerrainRenderComplete();
	}
}

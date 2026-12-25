package dev.g1ee.hearthandheritage.client.flight;

import dev.g1ee.hearthandheritage.client.mixin.sodium.SodiumRenderSectionManagerAccessor;
import dev.g1ee.hearthandheritage.client.mixin.sodium.SodiumWorldRendererAccessor;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.minecraft.core.SectionPos;

/** Only to be used when Sodium is there. */
public final class SodiumTerrain {
	/** A section of Sodium's terrain. */
	public interface Part {
		/** Whether it looks like the blocks in it do now. */
		boolean hearthAndHeritage$looksLikeNow();
	}

	private SodiumTerrain() {
	}

	static boolean isDone() {
		SodiumWorldRenderer renderer = SodiumWorldRenderer.instanceNullable();
		return renderer == null || renderer.isTerrainRenderComplete();
	}

	static boolean looksLikeNow(long section) {
		SodiumWorldRenderer renderer = SodiumWorldRenderer.instanceNullable();
		RenderSectionManager sections = renderer == null ? null : ((SodiumWorldRendererAccessor) renderer).getRenderSectionManager();
		return sections == null || !(((SodiumRenderSectionManagerAccessor) sections).findRenderSection(SectionPos.x(section), SectionPos.y(section), SectionPos.z(section)) instanceof Part part)
				|| part.hearthAndHeritage$looksLikeNow();
	}
}

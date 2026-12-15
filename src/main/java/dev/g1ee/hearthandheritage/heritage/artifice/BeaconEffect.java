package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

/**
 * Beacon Artifice ability.
 * <ul>
 *   <li>Right click (hold): the shared {@link ArtificeLineAbility} with obsidian blocks.</li>
 *   <li>Left click: nothing.</li>
 *   <li>Auto-block: {@link BeaconGuard} defensive obsidian pillars.</li>
 * </ul>
 */
final class BeaconEffect implements ArtificeItemEffect {
	static final float LINE_DAMAGE_PER_BLOCK = 8.0F;
	static final int MAX_LINE_BLOCKS = 16;
	/** The obsidian block's own place sound. */
	static final net.minecraft.sounds.SoundEvent PLACE_SOUND = Blocks.OBSIDIAN.defaultBlockState().getSoundType().getPlaceSound();
	static final ArtificeLineAbility LINE = new ArtificeLineAbility(Blocks.OBSIDIAN, LINE_DAMAGE_PER_BLOCK, PLACE_SOUND, MAX_LINE_BLOCKS);

	@Override
	public void onAttack(ServerPlayer player, ArtificeLook look) {
		// Left click does nothing.
	}

	@Override
	public void onUse(ServerPlayer player, ArtificeLook look) {
		// Right click is driven by ArtificeCameraPayload (hold), see ArtificeLineAbility.
	}

	@Override
	public @Nullable ArtificeLineAbility line() {
		return LINE;
	}


	@Override
	public void onInactive(ServerPlayer player) {
		LINE.stopIfOwn(player);
	}
}

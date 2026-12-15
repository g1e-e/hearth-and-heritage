package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

/**
 * Creaking heart Artifice ability.
 * <ul>
 *   <li>Right click (hold): the shared {@link ArtificeLineAbility} with pale oak wood.</li>
 *   <li>Left click: nothing.</li>
 * </ul>
 */
final class CreakingHeartEffect implements ArtificeItemEffect {
	static final float LINE_DAMAGE_PER_BLOCK = 4.0F;
	static final int MAX_LINE_BLOCKS = 12;
	static final ArtificeLineAbility LINE = new ArtificeLineAbility(Blocks.PALE_OAK_WOOD, LINE_DAMAGE_PER_BLOCK, net.minecraft.sounds.SoundEvents.CREAKING_SWAY, MAX_LINE_BLOCKS);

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

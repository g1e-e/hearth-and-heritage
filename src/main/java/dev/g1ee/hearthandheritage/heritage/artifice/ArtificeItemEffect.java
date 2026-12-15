package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.server.level.ServerPlayer;

/**
 * An Artifice-only item effect: what an item does instead of its normal left/right click while it is
 * the selected Artifice stack and Artifice is toggled on. Registered in {@link ArtificeItemEffects}.
 * Package-private: the only way in is {@link ArtificeServer}'s validated effect packet, which has
 * already checked ownership, the toggle, the selected item and that the player is not a spectator.
 */
interface ArtificeItemEffect {
	/** Left click. The vanilla attack / block breaking never runs while the effect is active. */
	void onAttack(ServerPlayer player, ArtificeLook look);

	/** Right click (once per press). The item's own use never runs while the effect is active. */
	void onUse(ServerPlayer player, ArtificeLook look);

	/**
	 * Called every tick (and right after Artifice is toggled or the slot changes) for a player whose
	 * selected Artifice stack is not this effect's item, or whose Artifice is off. Drop transient state.
	 */
	default void onInactive(ServerPlayer player) {
	}

	/** After the player joins or respawns (resync client-side feedback). */
	default void onJoin(ServerPlayer player) {
	}

	/** The right-click-hold line ability of this item, or null (driven by ArtificeCameraPayload). */
	default @org.jspecify.annotations.Nullable ArtificeLineAbility line() {
		return null;
	}

	/** The player's view rotation at the click, as reported by their client (validated, clamped). */
	record ArtificeLook(float yRot, float xRot, dev.g1ee.hearthandheritage.network.ArtificeEffectPayload.ClientHit clientHit) {
		static ArtificeLook of(float yRot, float xRot) {
			return of(yRot, xRot, dev.g1ee.hearthandheritage.network.ArtificeEffectPayload.ClientHit.NONE);
		}

		static ArtificeLook of(float yRot, float xRot, dev.g1ee.hearthandheritage.network.ArtificeEffectPayload.ClientHit clientHit) {
			float yaw = Float.isFinite(yRot) ? net.minecraft.util.Mth.wrapDegrees(yRot) : 0.0F;
			float pitch = Float.isFinite(xRot) ? net.minecraft.util.Mth.clamp(xRot, -90.0F, 90.0F) : 0.0F;
			return new ArtificeLook(yaw, pitch, clientHit);
		}
	}
}

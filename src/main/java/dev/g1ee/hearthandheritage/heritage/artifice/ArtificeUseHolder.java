package dev.g1ee.hearthandheritage.heritage.artifice;

/**
 * Per-entity storage for the in-progress Artifice use, implemented by {@code LivingEntityMixin}.
 *
 * <p>The state lives on the entity instance itself rather than in a shared map: {@code Entity}
 * defines {@code equals}/{@code hashCode} by entity id, and in singleplayer the client's
 * {@code LocalPlayer} and the integrated server's {@code ServerPlayer} share one id, so a map
 * keyed by entity let one side overwrite and then remove the other side's use (the server then
 * released the hotbar item instead of the Artifice trident and nothing was thrown).
 */
public interface ArtificeUseHolder {
	Object hh$artificeUse();

	/** Ignored unless {@code key} is Artifice's private key (see {@link Artifice#isUseKey}). */
	void hh$setArtificeUse(Object key, Object use);
}

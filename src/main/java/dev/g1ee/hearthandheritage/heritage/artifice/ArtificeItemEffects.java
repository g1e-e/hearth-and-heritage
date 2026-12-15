package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Registry of Artifice-only item effects (item to handler). Add a new effect by registering it in
 * {@link #bootstrap()}; the client side only needs {@link Artifice#hasItemEffect(ItemStack)} to know
 * that clicks with that item go to the server as effect intents instead of vanilla attacks/uses.
 */
final class ArtificeItemEffects {
	private static final Map<Item, ArtificeItemEffect> EFFECTS = Collections.synchronizedMap(new IdentityHashMap<>());
	private static boolean bootstrapped;

	private ArtificeItemEffects() {
	}

	static synchronized void bootstrap() {
		if (bootstrapped) {
			return;
		}
		bootstrapped = true;
		register(Items.RECOVERY_COMPASS, new RecoveryCompassEffect());
		register(Items.CREAKING_HEART, new CreakingHeartEffect());
		register(Items.BEACON, new BeaconEffect());
	}

	private static void register(Item item, ArtificeItemEffect effect) {
		if (EFFECTS.putIfAbsent(item, effect) != null) {
			throw new IllegalStateException("Duplicate Artifice item effect for " + item);
		}
	}

	static @Nullable ArtificeItemEffect get(ItemStack stack) {
		return stack.isEmpty() ? null : EFFECTS.get(stack.getItem());
	}

	static boolean has(@Nullable ItemStack stack) {
		return stack != null && get(stack) != null;
	}

	static Iterable<ArtificeItemEffect> all() {
		synchronized (EFFECTS) {
			return java.util.List.copyOf(EFFECTS.values());
		}
	}
}

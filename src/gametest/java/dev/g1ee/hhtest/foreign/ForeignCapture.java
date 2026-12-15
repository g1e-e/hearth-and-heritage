package dev.g1ee.hhtest.foreign;

import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.Map;

/**
 * GameTest-only stand-in for another mod that captures a hand/weapon read with a {@code @Redirect},
 * the way GlitchCore captures {@code startUseItem_stack} (TIN-12). Each site records the stack its
 * redirect saw; a null capture after the action means our hooks skipped the call and the other
 * mod's state was left unset.
 */
public final class ForeignCapture {
	public enum Site { USE_ITEM, USE_ITEM_ON, DESTROY_BLOCK, ATTACK_WEAPON, INTERACT_ON, DESTROY_SPEED }

	private static final Map<Site, ItemStack> SEEN = new EnumMap<>(Site.class);
	private static final Map<Site, Integer> CALLS = new EnumMap<>(Site.class);

	private ForeignCapture() {
	}

	public static ItemStack record(Site site, ItemStack read) {
		SEEN.put(site, read);
		CALLS.merge(site, 1, Integer::sum);
		return read;
	}

	public static void reset() {
		SEEN.clear();
		CALLS.clear();
	}

	public static ItemStack seen(Site site) {
		return SEEN.get(site);
	}

	public static int calls(Site site) {
		return CALLS.getOrDefault(site, 0);
	}
}

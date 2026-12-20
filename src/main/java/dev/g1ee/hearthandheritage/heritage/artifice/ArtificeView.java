package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemStack;

/**
 * Read-only views of an Artifice stack for other mods' gameplay code (their entities, Fabric event
 * listeners): a copy carrying a transient marker component (never saved, never sent). Changing a
 * view changes nothing, and a view (or any copy of it) cannot be put into the world: item
 * entities, player inventories, equipment slots, menu slots, simple containers and the menu
 * cursor turn it into an empty stack. So another mod can see the Artifice item but cannot take or
 * duplicate it.
 */
public final class ArtificeView {
	static final DataComponentType<Unit> MARKER = DataComponentType.<Unit>builder()
			.networkSynchronized(net.minecraft.network.codec.StreamCodec.unit(Unit.INSTANCE)).build(); // never persistent

	private ArtificeView() {
	}

	static void init() {
		dev.g1ee.hearthandheritage.platform.ModRegistries.component("artifice_view", () -> MARKER);
	}

	static ItemStack of(ItemStack live) {
		if (live.isEmpty()) {
			return ItemStack.EMPTY;
		}
		ItemStack view = live.copy();
		view.set(MARKER, Unit.INSTANCE);
		return view;
	}

	public static boolean isView(ItemStack stack) {
		return !stack.isEmpty() && stack.has(MARKER);
	}

	/** What a storage write receives instead of {@code stack}: EMPTY for a view, otherwise unchanged. */
	public static ItemStack materialize(ItemStack stack) {
		return isView(stack) ? ItemStack.EMPTY : stack;
	}
}

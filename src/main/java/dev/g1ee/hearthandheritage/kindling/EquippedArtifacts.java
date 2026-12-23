package dev.g1ee.hearthandheritage.kindling;

import com.mojang.serialization.Codec;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * The items in a player's artifact slots, saved with the player. Always holds {@link #SIZE} slots; a
 * Kindling can only use the first (see {@link Kindling#unlockedSlots}).
 */
public final class EquippedArtifacts extends SimpleContainer {
	public static final int SIZE = 3;
	public static final Codec<EquippedArtifacts> CODEC = ItemStack.OPTIONAL_CODEC.listOf()
			.xmap(EquippedArtifacts::new, artifacts -> List.copyOf(artifacts.getItems()));

	public EquippedArtifacts() {
		super(SIZE);
	}

	private EquippedArtifacts(List<ItemStack> items) {
		this();
		for (int i = 0; i < Math.min(SIZE, items.size()); i++) {
			this.setItem(i, items.get(i));
		}
	}

	@Override
	public int getMaxStackSize() {
		return 1;
	}
}

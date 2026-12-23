package dev.g1ee.hearthandheritage.kindling;

import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Every artifact. Register during mod initialization on both sides. There are none yet, so for now
 * the artifact slots accept nothing.
 */
public final class Artifacts {
	private static final Map<Identifier, Artifact> BY_ID = new HashMap<>();
	private static final Map<Item, Artifact> BY_ITEM = new HashMap<>();

	private Artifacts() {
	}

	public static synchronized Artifact register(Artifact artifact) {
		if (BY_ID.containsKey(artifact.id()) || BY_ITEM.containsKey(artifact.item())) {
			throw new IllegalStateException("Duplicate artifact " + artifact.id() + " (" + artifact.item() + ")");
		}
		BY_ID.put(artifact.id(), artifact);
		BY_ITEM.put(artifact.item(), artifact);
		return artifact;
	}

	public static @Nullable Artifact get(@Nullable Identifier id) {
		return id == null ? null : BY_ID.get(id);
	}

	public static @Nullable Artifact of(ItemStack stack) {
		return stack.isEmpty() ? null : BY_ITEM.get(stack.getItem());
	}
}

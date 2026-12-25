package dev.g1ee.hearthandheritage.timefreeze;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** The parts of one level where time stands still, by the player who holds each. Every level has one, on both sides. */
public final class FrozenBoxes {
	/** Put on every level by a mixin. */
	public interface Holder {
		FrozenBoxes hearthAndHeritage$frozenBoxes();
	}

	private final Map<UUID, FreezeBox> boxes = new LinkedHashMap<>();
	/** Who has let go of theirs, and how far away the destination is. */
	private final Map<UUID, Double> settled = new HashMap<>();
	/** Boxes around something in flight after a swap, which are kept under an id of their own, and who made them. */
	private final Map<UUID, UUID> makers = new HashMap<>();
	private final LongSet anchors = new LongOpenHashSet();

	public boolean isEmpty() {
		return boxes.isEmpty();
	}

	public Map<UUID, FreezeBox> all() {
		return Collections.unmodifiableMap(boxes);
	}

	public @Nullable FreezeBox get(UUID owner) {
		return boxes.get(owner);
	}

	public void put(UUID owner, FreezeBox box) {
		boxes.put(owner, box);
	}

	/** A box around something that is flying after a swap. */
	public void putFlying(UUID id, UUID maker, FreezeBox box) {
		makers.put(id, maker);
		boxes.put(id, box);
	}

	public boolean isFlying(UUID id) {
		return makers.containsKey(id);
	}

	/** Who made a box, and so is never frozen by it. */
	public UUID maker(UUID id) {
		return makers.getOrDefault(id, id);
	}

	/** The box stays where it is from now on, and its owner chooses where to swap it with. */
	public void settle(UUID owner, double distance) {
		settled.put(owner, distance);
	}

	public boolean isSettled(UUID owner) {
		return settled.containsKey(owner);
	}

	/** How far from its owner's eyes the middle of the destination is. */
	public double distance(UUID owner) {
		return settled.getOrDefault(owner, 0.0);
	}

	public void remove(UUID owner) {
		boxes.remove(owner);
		settled.remove(owner);
		makers.remove(owner);
		if (boxes.isEmpty()) {
			anchors.clear();
		}
	}

	/** Blocks outside that stand still too, because they drive something frozen. Refilled every tick. */
	public LongSet anchors() {
		return anchors;
	}
}

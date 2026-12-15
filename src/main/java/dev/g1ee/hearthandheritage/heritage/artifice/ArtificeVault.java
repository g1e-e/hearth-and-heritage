package dev.g1ee.hearthandheritage.heritage.artifice;

import com.mojang.serialization.Codec;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The owner's 5 private Artifice stacks. Stored only in a private, persistent, copy-on-death
 * player attachment; never in any inventory, equipment slot or container. Package-private on
 * purpose: nothing outside this package can reach or mutate it.
 */
final class ArtificeVault {
	static final int SIZE = 5;

	/**
	 * Largest stack an Artifice slot holds: one item. Artifice consumables are never used up (the
	 * selected vanilla hotbar item pays instead), so a slot never needs more than one. Older saves
	 * with bigger stacks keep one and relocate the rest (see {@link #fromCodec}).
	 */
	static final int MAX_STACK = 1;

	/** Durability points every damaged item in any Artifice vault regains per server tick (1 XP point each). */
	static final int REGEN_PER_TICK = 1;

	/** Server ticks between batched syncs of regen-only changes (the open inventory menu updates every tick anyway). */
	static final int REGEN_SYNC_INTERVAL = 20;

	/** The Artifice stack limit for this item: always {@link #MAX_STACK} (1). */
	static int maxStack(ItemStack stack) {
		return Math.min(MAX_STACK, Math.max(1, stack.getMaxStackSize()));
	}

	/**
	 * One stack of any size. Vanilla's ItemStack codec caps "count" at 99, so the item is stored with
	 * count 1 and the real count in a separate int field.
	 */
	static final Codec<ItemStack> BIG_STACK_CODEC = RecordCodecBuilder.create(instance -> instance.group(
			ItemStack.OPTIONAL_CODEC.fieldOf("item").forGetter(stack -> stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1)),
			Codec.INT.optionalFieldOf("count", 0).forGetter(stack -> stack.isEmpty() ? 0 : stack.getCount())
	).apply(instance, ArtificeVault::bigStack));

	static final Codec<ArtificeVault> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			// Pre-TIN-8 saves: plain ItemStacks (counts <= 99). Read only; never written again.
			ItemStack.OPTIONAL_CODEC.listOf().optionalFieldOf("items", List.of()).forGetter(vault -> List.of()),
			BIG_STACK_CODEC.listOf().optionalFieldOf("stacks", List.of()).forGetter(ArtificeVault::itemList),
			// Stacks that did not fit in SIZE when a larger vault was loaded; cleared after join relocation.
			BIG_STACK_CODEC.listOf().optionalFieldOf("overflow", List.of()).forGetter(ArtificeVault::overflowList),
			Codec.INT.optionalFieldOf("selected", 0).forGetter(vault -> vault.selected)
	).apply(instance, ArtificeVault::fromCodec));

	private static ItemStack bigStack(ItemStack item, int count) {
		if (item.isEmpty() || count <= 0) {
			return ItemStack.EMPTY;
		}
		// Full count kept here; fromCodec keeps 1 in the slot and relocates the rest.
		return item.copyWithCount(count);
	}

	/** Splits a loaded stack into normal-size chunks (for the inventory or the ground). */
	private static void addChunks(List<ItemStack> out, ItemStack stack) {
		int chunk = Math.max(1, stack.getMaxStackSize());
		int left = stack.getCount();
		while (left > 0) {
			int n = Math.min(chunk, left);
			out.add(stack.copyWithCount(n));
			left -= n;
		}
	}

	private final ItemStack[] items = new ItemStack[SIZE];
	int selected;
	/** Toggle state. Not persisted: Artifice starts off after every login. */
	boolean active;
	/** Needs a sync packet to the owner. */
	boolean dirty = true;
	/** Copy of the Artifice stack whose main-hand attribute modifiers are currently applied, or null. */
	@Nullable ItemStack attributesApplied;
	/** Copy of the hotbar item when the modifiers above were applied. */
	ItemStack attributesHotbar = ItemStack.EMPTY;

	/**
	 * Copies of what the owner's client was last sent, with any regen since then applied; catches
	 * in-place changes (a used totem, Mending) without counting regen as a change.
	 */
	private final ItemStack[] lastSent = new ItemStack[SIZE];
	/** Regen changed something the client has not been sent yet (flushed every REGEN_SYNC_INTERVAL ticks). */
	boolean regenPending;

	ArtificeVault() {
		Arrays.fill(this.items, ItemStack.EMPTY);
		Arrays.fill(this.lastSent, ItemStack.EMPTY);
	}

	/** True if a stack was changed in place since the last sync. Also normalises used-up stacks to EMPTY. */
	boolean changedSinceSync() {
		boolean changed = false;
		for (int i = 0; i < SIZE; i++) {
			if (this.items[i] != ItemStack.EMPTY && this.items[i].isEmpty()) {
				this.items[i] = ItemStack.EMPTY;
			}
			if (!ItemStack.matches(this.items[i], this.lastSent[i])) {
				changed = true;
			}
		}
		return changed;
	}

	void markSynced() {
		for (int i = 0; i < SIZE; i++) {
			this.lastSent[i] = this.items[i].copy();
		}
		this.regenPending = false;
	}

	/** Whether this stack would regain durability: damageable (so not Unbreakable) and damaged. */
	static boolean canRegen(ItemStack stack) {
		return !stack.isEmpty() && stack.isDamageableItem() && stack.getDamageValue() > 0;
	}

	/** Repairs {@link #REGEN_PER_TICK} damage in place. Returns true if the stack changed. */
	static boolean regen(ItemStack stack) {
		if (!canRegen(stack)) {
			return false;
		}
		stack.setDamageValue(Math.max(0, stack.getDamageValue() - REGEN_PER_TICK));
		return true;
	}

	/**
	 * Regen of one slot's live stack (in place, so the slot identity never changes). The last-sent
	 * copy is advanced the same way when it was in step, so regen alone never forces a full sync.
	 */
	boolean regenSlot(int slot) {
		ItemStack live = this.items[slot];
		if (!canRegen(live)) {
			return false;
		}
		boolean inStep = ItemStack.matches(live, this.lastSent[slot]);
		regen(live);
		if (inStep) {
			regen(this.lastSent[slot]);
		}
		this.regenPending = true;
		return true;
	}

	/**
	 * Stacks loaded from a larger vault (or a previous overflow field) that still need a home.
	 * They wait for {@link #relocateOverflow} (join and the server tick).
	 */
	private final List<ItemStack> overflow = new ArrayList<>();

	private static ArtificeVault fromCodec(List<ItemStack> legacy, List<ItemStack> stacks, List<ItemStack> savedOverflow, int selected) {
		ArtificeVault vault = new ArtificeVault();
		List<ItemStack> list = stacks.isEmpty() ? legacy : stacks;
		List<ItemStack> extras = new ArrayList<>();
		List<ItemStack> spill = new ArrayList<>();
		for (int i = 0; i < list.size(); i++) {
			ItemStack stack = list.get(i);
			if (stack == null || stack.isEmpty()) {
				continue;
			}
			if (i < SIZE) {
				vault.items[i] = stack.copyWithCount(1);
				if (stack.getCount() > 1) {
					HearthAndHeritage.LOGGER.info("Artifice slot {} held {} x{}; kept 1, relocating {}", i, stack.getItem(), stack.getCount(), stack.getCount() - 1);
					extras.add(stack.copyWithCount(stack.getCount() - 1));
				}
			} else {
				spill.add(stack);
			}
		}
		// Whole stacks from slots past SIZE (older, larger vaults) move into empty slots, one each.
		for (int i = 0; i < SIZE && !spill.isEmpty(); i++) {
			if (vault.items[i].isEmpty()) {
				ItemStack next = spill.removeFirst();
				vault.items[i] = next.copyWithCount(1);
				if (next.getCount() > 1) {
					extras.add(next.copyWithCount(next.getCount() - 1));
				}
				vault.dirty = true;
			}
		}
		extras.addAll(spill);
		for (ItemStack stack : savedOverflow) {
			if (stack != null && !stack.isEmpty()) {
				extras.add(stack);
			}
		}
		for (ItemStack stack : extras) {
			addChunks(vault.overflow, stack);
		}
		vault.selected = selected >= 0 && selected < SIZE ? selected : 0;
		return vault;
	}

	/**
	 * Puts every pending extra into the player's inventory, then drops whatever still does not
	 * fit at the player's feet. Extras never go into other vault slots (one item per slot).
	 */
	void relocateOverflow(ServerPlayer player) {
		if (this.overflow.isEmpty()) {
			return;
		}
		for (ItemStack stack : this.overflow) {
			if (stack == null || stack.isEmpty()) {
				continue;
			}
			player.getInventory().add(stack);
			if (!stack.isEmpty()) {
				player.drop(stack, false);
			}
		}
		this.overflow.clear();
		this.dirty = true;
	}

	private List<ItemStack> itemList() {
		return List.of(this.items);
	}

	private List<ItemStack> overflowList() {
		return List.copyOf(this.overflow);
	}

	/** Visible to GameTests in this package. */
	List<ItemStack> pendingOverflow() {
		return List.copyOf(this.overflow);
	}

	/** Live stack. Only for owner-checked code in this package. */
	ItemStack get(int slot) {
		return this.items[slot];
	}

	void set(int slot, @Nullable ItemStack stack) {
		if (stack != null && stack.getCount() > MAX_STACK) {
			// Never more than one per slot; anything extra waits for relocateOverflow.
			addChunks(this.overflow, stack.copyWithCount(stack.getCount() - MAX_STACK));
			stack = stack.copyWithCount(MAX_STACK);
		}
		this.items[slot] = stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack;
		this.dirty = true;
	}

	boolean hasOverflow() {
		return !this.overflow.isEmpty();
	}

	List<ItemStack> copies() {
		List<ItemStack> out = new ArrayList<>(SIZE);
		for (ItemStack stack : this.items) {
			out.add(stack.copy());
		}
		return out;
	}

	void resetTransientState() {
		this.attributesApplied = null;
		this.attributesHotbar = ItemStack.EMPTY;
		this.dirty = true;
	}
}

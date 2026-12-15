package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * One of the Artifice menu slots added to the player's {@link InventoryMenu} (indices 46 through 45+COUNT).
 *
 * <p>The slot is backed by an always-empty dummy {@link Container}, so container/transfer-API
 * views of it are empty. On the server, {@link #getItem()} returns the live vault stack only while
 * the owner's own inventory click is being processed; everywhere else it returns a copy, and
 * {@link #set}/{@link #remove} do nothing. Non-owners see an inactive, empty, locked slot.
 */
public final class ArtificeSlot extends Slot {
	public static final int COUNT = ArtificeVault.SIZE;

	private static final Container NO_CONTAINER = new EmptyContainer();

	private final Player owner;
	private final int artificeIndex;

	private ArtificeSlot(Player owner, int artificeIndex) {
		super(NO_CONTAINER, artificeIndex, 0, 0);
		this.owner = owner;
		this.artificeIndex = artificeIndex;
	}

	/** Called from the InventoryMenu constructor mixin. */
	public static void addTo(InventoryMenu menu, Player owner, Consumer<Slot> addSlot) {
		// Needs the vanilla slots in place and no Artifice slots yet. Extra slots from other mods may
		// already follow the vanilla ones (e.g. Trinkets); the Artifice slots are then appended after them.
		if (owner == null || menu.slots.size() < InventoryMenu.SHIELD_SLOT + 1 || menu.slots.stream().anyMatch(ArtificeSlot.class::isInstance)) {
			return;
		}
		for (int i = 0; i < COUNT; i++) {
			addSlot.accept(new ArtificeSlot(owner, i));
		}
	}

	public int artificeIndex() {
		return this.artificeIndex;
	}

	private @Nullable ArtificeVault serverVault() {
		return this.owner instanceof ServerPlayer player ? ArtificeServer.vault(player) : null;
	}

	private @Nullable ArtificeClientBridge clientMirror() {
		ArtificeClientBridge bridge = Artifice.clientBridge();
		return bridge != null && this.owner.level().isClientSide() && bridge.isLocalArtifice(this.owner) ? bridge : null;
	}

	@Override
	public ItemStack getItem() {
		ArtificeVault vault = this.serverVault();
		if (vault != null) {
			ItemStack live = vault.get(this.artificeIndex);
			return Artifice.inClick(this.owner) ? live : live.copy();
		}
		ArtificeClientBridge mirror = this.clientMirror();
		return mirror != null ? mirror.stack(this.artificeIndex) : ItemStack.EMPTY;
	}

	@Override
	public void set(ItemStack stack) {
		ArtificeVault vault = this.serverVault();
		if (vault != null) {
			if (Artifice.inClick(this.owner)) {
				vault.set(this.artificeIndex, stack);
			}
			return;
		}
		ArtificeClientBridge mirror = this.clientMirror();
		if (mirror != null) {
			mirror.setStack(this.artificeIndex, stack);
		}
	}

	@Override
	public void setByPlayer(ItemStack stack, ItemStack previous) {
		this.set(stack);
	}

	@Override
	public void setChanged() {
		ArtificeVault vault = this.serverVault();
		if (vault != null && Artifice.inClick(this.owner)) {
			vault.dirty = true;
		}
	}

	@Override
	public ItemStack remove(int amount) {
		ArtificeVault vault = this.serverVault();
		if (vault != null) {
			if (!Artifice.inClick(this.owner)) {
				return ItemStack.EMPTY;
			}
			ItemStack removed = vault.get(this.artificeIndex).split(amount);
			vault.set(this.artificeIndex, vault.get(this.artificeIndex));
			return removed;
		}
		ArtificeClientBridge mirror = this.clientMirror();
		if (mirror != null) {
			ItemStack removed = mirror.stack(this.artificeIndex).split(amount);
			mirror.setStack(this.artificeIndex, mirror.stack(this.artificeIndex));
			return removed;
		}
		return ItemStack.EMPTY;
	}

	/** One item per Artifice slot ({@link ArtificeVault#MAX_STACK}). */
	@Override
	public int getMaxStackSize() {
		return ArtificeVault.MAX_STACK;
	}

	/** One item per Artifice slot, whatever the item's normal max. */
	@Override
	public int getMaxStackSize(ItemStack stack) {
		return ArtificeVault.maxStack(stack);
	}

	/** True when this stack is bigger than the item's normal max (only possible in Artifice). */
	public static boolean oversized(ItemStack stack) {
		return !stack.isEmpty() && stack.getCount() > stack.getMaxStackSize();
	}

	/**
	 * Every vanilla take path (pickup, right-click half, merge onto the cursor, Q / Ctrl+Q throw,
	 * pick-all) goes through here: never take more than the item's normal max stack size, so no
	 * oversized stack can exist outside Artifice. The rest stays in the slot.
	 */
	@Override
	public java.util.Optional<ItemStack> tryRemove(int amount, int maxAmount, Player player) {
		int normal = Math.max(1, this.getItem().getMaxStackSize());
		return super.tryRemove(Math.min(amount, normal), Math.min(maxAmount, normal), player);
	}

	private boolean ownerCanEdit(Player player) {
		if (player != this.owner) {
			return false;
		}
		if (this.owner.level().isClientSide()) {
			return this.clientMirror() != null;
		}
		return this.serverVault() != null && Artifice.inClick(this.owner);
	}

	@Override
	public boolean mayPlace(ItemStack stack) {
		return this.ownerCanEdit(this.owner);
	}

	@Override
	public boolean mayPickup(Player player) {
		boolean r = this.ownerCanEdit(player);
		return r;
	}

	@Override
	public boolean isActive() {
		if (this.owner.level().isClientSide()) {
			ArtificeClientBridge mirror = this.clientMirror();
			return mirror != null && mirror.slotsVisible(this.owner);
		}
		return this.serverVault() != null;
	}

	@Override
	public boolean isHighlightable() {
		return this.isActive();
	}

	/** Always-empty container behind the Artifice slots, so container views of them hold nothing. */
	private static final class EmptyContainer implements Container {
		@Override
		public int getContainerSize() {
			return 0;
		}

		@Override
		public boolean isEmpty() {
			return true;
		}

		@Override
		public ItemStack getItem(int slot) {
			return ItemStack.EMPTY;
		}

		@Override
		public ItemStack removeItem(int slot, int count) {
			return ItemStack.EMPTY;
		}

		@Override
		public ItemStack removeItemNoUpdate(int slot) {
			return ItemStack.EMPTY;
		}

		@Override
		public void setItem(int slot, ItemStack stack) {
		}

		@Override
		public void setChanged() {
		}

		@Override
		public boolean stillValid(Player player) {
			return true;
		}

		@Override
		public void clearContent() {
		}
	}
}

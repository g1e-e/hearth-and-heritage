package dev.g1ee.hearthandheritage.heritage.artifice;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Internal hooks that let the selected Artifice stack drive the owner's actions without ever
 * being placed in a hand, inventory slot or container.
 *
 * <h2>Model</h2>
 * An action (attack, mining, use, use-on, interact, stab) opens a <em>frame</em>: a working copy
 * {@code W} of the selected vault stack plus a snapshot. Vanilla's own call sites inside that
 * action are rewired (mixins on the specific call sites, i.e. lexically) to use {@code W} instead
 * of the main-hand item. When the action finishes, {@code W} (or the replacement vanilla produced,
 * e.g. a filled bucket) is copied back into the vault, but only if the vault slot still equals
 * the snapshot. The player's real main hand is never written.
 *
 * <p>Item/block callbacks such as {@code Item.use} need {@code player.getItemInHand(hand)} to
 * return the stack being used, so around exactly those calls a short <em>getter scope</em> (GS)
 * is open. Inside it, main-hand reads return {@code W} only when every frame on the call stack
 * between the read and the scope entry is vanilla, Minecraft-library, this mod, or an
 * {@link Item}/{@link Block}/{@link BlockEntity} subclass. Any other code on that path (for
 * example a Fabric API event listener, or another mod's helper) gets a throw-away copy, and its
 * main-hand writes are ignored, so it can neither remove nor modify the Artifice stack.
 *
 * <h2>Logical main hand (TIN-7)</h2>
 * While Artifice is on with a slot selected, {@code getItemBySlot(MAINHAND)} (and so
 * {@code getMainHandItem}, {@code getItemInHand(MAIN_HAND)}, {@code getWeaponItem}, slot access
 * for {@code weapon.mainhand}) reports the selected Artifice stack to trusted readers: vanilla
 * code, Minecraft libraries, this mod and Item/Block/BlockEntity subclasses, judged by the first
 * frame past the accessor methods. Other code (another mod's classes, or another mod's mixin
 * handler merged into a vanilla class) keeps seeing the real hotbar item. Inside a frame the
 * frame's working stack is reported instead. A few vanilla paths are marked <em>visual</em> and
 * always read the hotbar item: equipment change detection and broadcast (so other players only
 * ever receive the hotbar item), entity pairing, the F swap-hands packet, {@code /item}
 * reads, and the hand re-check inside a non-Artifice item use. Main-hand <em>writes</em> outside
 * a frame always go to the real hotbar slot; nothing outside owner-checked code in this package
 * ever writes the vault.
 *
 * <p>Every entry point is restricted to callers in {@code net.minecraft}/{@code com.mojang}
 * (where this mod's mixins are merged) or this mod; other callers get a no-op. Vault access is
 * owner-checked on every call (see {@link ArtificeServer#vault}).
 */
public final class Artifice {
	private static final StackWalker WALKER = StackWalker.getInstance(Set.of(StackWalker.Option.RETAIN_CLASS_REFERENCE));
	private static final String SCOPE_MARKER = "hh$scope";

	private static final ThreadLocal<Frame> FRAME = new ThreadLocal<>();
	private static final AtomicInteger OPEN_FRAMES = new AtomicInteger();
	private static final AtomicInteger OPEN_SCOPES = new AtomicInteger();
	private static final ThreadLocal<ItemStack> PENDING_VIEW = new ThreadLocal<>();
	private static final ThreadLocal<Player> CLICK_SCOPE = new ThreadLocal<>();
	private static final ThreadLocal<int[]> VISUAL = ThreadLocal.withInitial(() -> new int[1]);

	private static volatile @Nullable ArtificeClientBridge clientBridge;
	private static volatile boolean warnedUntrusted;

	private Artifice() {
	}

	// ------------------------------------------------------------------------------------------
	// Stores: the server vault (authoritative) or the client mirror (prediction only)
	// ------------------------------------------------------------------------------------------

	abstract static class Store {
		abstract boolean active();

		abstract int selected();

		abstract ItemStack get(int slot);

		abstract void set(int slot, ItemStack stack);
	}

	private static final class VaultStore extends Store {
		private final ArtificeVault vault;

		VaultStore(ArtificeVault vault) {
			this.vault = vault;
		}

		@Override
		boolean active() {
			return this.vault.active;
		}

		@Override
		int selected() {
			return this.vault.selected;
		}

		@Override
		ItemStack get(int slot) {
			return this.vault.get(slot);
		}

		@Override
		void set(int slot, ItemStack stack) {
			this.vault.set(slot, stack);
		}
	}

	private static final class MirrorStore extends Store {
		private final ArtificeClientBridge bridge;

		MirrorStore(ArtificeClientBridge bridge) {
			this.bridge = bridge;
		}

		@Override
		boolean active() {
			return this.bridge.active();
		}

		@Override
		int selected() {
			return this.bridge.selected();
		}

		@Override
		ItemStack get(int slot) {
			return this.bridge.stack(slot);
		}

		@Override
		void set(int slot, ItemStack stack) {
			this.bridge.setStack(slot, stack);
		}
	}

	static @Nullable Store store(@Nullable Entity entity) {
		if (!(entity instanceof Player player)) {
			return null;
		}
		if (player.level().isClientSide()) {
			ArtificeClientBridge bridge = clientBridge;
			return bridge != null && bridge.isLocalArtifice(player) ? new MirrorStore(bridge) : null;
		}
		if (player instanceof ServerPlayer serverPlayer) {
			ArtificeVault vault = ArtificeServer.vault(serverPlayer);
			return vault == null ? null : new VaultStore(vault);
		}
		return null;
	}

	static @Nullable ArtificeClientBridge clientBridge() {
		return clientBridge;
	}

	public static void registerClientBridge(ArtificeClientBridge bridge) {
		if (!callerTrusted()) {
			return;
		}
		if (clientBridge != null) {
			throw new IllegalStateException("Artifice client bridge already registered");
		}
		clientBridge = bridge;
	}

	// ------------------------------------------------------------------------------------------
	// Caller checks
	// ------------------------------------------------------------------------------------------

	/** The caller of the public hook that called this must be vanilla (mixin-merged) or this mod. */
	private static boolean callerTrusted() {
		Class<?> caller = WALKER.walk(frames -> frames.skip(2).findFirst()).map(StackWalker.StackFrame::getDeclaringClass).orElse(null);
		if (caller != null) {
			String name = caller.getName();
			if (name.startsWith("net.minecraft.") || name.startsWith("com.mojang.") || name.startsWith("dev.g1ee.hearthandheritage.")) {
				return true;
			}
		}
		if (!warnedUntrusted) {
			warnedUntrusted = true;
			HearthAndHeritage.LOGGER.warn("Ignored a call into Artifice internals from untrusted code: {}", caller);
		}
		return false;
	}

	private static boolean trustedForScope(Class<?> type) {
		String name = type.getName();
		if (name.startsWith("net.minecraft.") || name.startsWith("com.mojang.") || name.startsWith("java.")
				|| name.startsWith("jdk.") || name.startsWith("sun.") || name.startsWith("dev.g1ee.hearthandheritage.")
				|| name.startsWith("org.spongepowered.") || name.startsWith("com.llamalad7.mixinextras.")
				|| name.startsWith("it.unimi.dsi.fastutil.") || name.startsWith("com.google.common.")) {
			return true;
		}
		return Item.class.isAssignableFrom(type) || Block.class.isAssignableFrom(type) || BlockEntity.class.isAssignableFrom(type);
	}

	/** True when every frame between here and the innermost getter-scope entry is trusted. */
	private static boolean scopeChainTrusted() {
		return WALKER.walk(frames -> {
			var iterator = frames.iterator();
			while (iterator.hasNext()) {
				StackWalker.StackFrame frame = iterator.next();
				Class<?> type = frame.getDeclaringClass();
				if (type == Artifice.class) {
					continue;
				}
				if (frame.getMethodName().contains(SCOPE_MARKER)) {
					return true;
				}
				if (!trustedForScope(type)) {
					return false;
				}
			}
			return false;
		});
	}

	// ------------------------------------------------------------------------------------------
	// Frames
	// ------------------------------------------------------------------------------------------

	/** One action using the selected Artifice stack. Opaque outside this package. */
	public static final class Frame {
		final Player player;
		final Store store;
		final int slot;
		final ItemStack snapshot;
		final ItemStack work;
		@Nullable ItemStack replacement;
		int depth = 1;
		int scopes;
		boolean dynamicWeapon;
		@Nullable Frame outer;
		/** A replacement here is a hand-over (armor stand, equip swap), not a use-up. */
		boolean transfer;
		/** Blank-hand sections: the Artifice stack reads as an empty hand (consuming action, nothing to pay with). */
		int blank;
		final Payment payment = new Payment();

		private Frame(Player player, Store store, int slot, ItemStack live) {
			this.player = player;
			this.store = store;
			this.slot = slot;
			this.snapshot = live.copy();
			this.work = live.copy();
		}

		ItemStack current() {
			if (this.blank > 0) {
				return ItemStack.EMPTY;
			}
			return this.replacement != null ? this.replacement : this.work;
		}
	}

	/** What an Artifice action has paid with the vanilla hotbar item so far. */
	static final class Payment {
		/** At least one count reduction was paid (or was free: infinite materials). */
		boolean paid;
		/** A count reduction found nothing to pay with (empty vanilla slot). */
		boolean unpaid;
		/** One unit of the last vanilla item paid with (thrown weapons show and return it). */
		@Nullable ItemStack lastPaid;
	}

	private static @Nullable Frame frameFor(Entity entity) {
		for (Frame frame = FRAME.get(); frame != null; frame = frame.outer) {
			if (frame.player == entity) {
				return frame;
			}
		}
		return null;
	}

	/** Opens (or re-enters) a frame for a main-hand action of {@code player} if Artifice is on. */
	public static @Nullable Frame openFrame(Player player, InteractionHand hand) {
		if (hand != InteractionHand.MAIN_HAND || !callerTrusted()) {
			return null;
		}
		Frame existing = frameFor(player);
		if (existing != null) {
			existing.depth++;
			return existing;
		}
		Store store = store(player);
		if (store == null || !store.active()) {
			return null;
		}
		int slot = store.selected();
		if (slot < 0 || slot >= ArtificeVault.SIZE) {
			return null;
		}
		Frame frame = new Frame(player, store, slot, store.get(slot));
		markOwned(frame.work, player);
		frame.outer = FRAME.get();
		FRAME.set(frame);
		OPEN_FRAMES.incrementAndGet();
		return frame;
	}

	public static void closeFrame(@Nullable Frame frame) {
		if (frame == null || !callerTrusted()) {
			return;
		}
		if (--frame.depth > 0) {
			return;
		}
		unlink(frame);
		OPEN_FRAMES.decrementAndGet();
		if (frame.scopes > 0) {
			OPEN_SCOPES.addAndGet(-frame.scopes);
			frame.scopes = 0;
		}
		frame.blank = 0;
		ItemStack result = frame.current();
		if (frame.replacement != null && !frame.transfer) {
			// The action swapped the Artifice stack for something else (an emptied bucket, a modded
			// item turning into another): that is a use-up. The vanilla item pays (unless it already
			// paid during this action), the product goes to the inventory unless it is just the Artifice
			// item's own remainder, and the Artifice stack itself stays.
			result = settleReplacement(frame.player, frame.payment, frame.work, frame.replacement);
		}
		UseState use = getUse(frame.player);
		if (use == null || use.stack != frame.work) {
			markOwned(frame.work, null);
		}
		writeBack(frame.store, frame.slot, frame.snapshot, result);
		if (use != null && use.snapshot == null) {
			use.slot = frame.slot;
			use.snapshot = frame.store.get(frame.slot).copy();
		}
	}

	private static void unlink(Frame frame) {
		Frame top = FRAME.get();
		if (top == frame) {
			if (frame.outer == null) {
				FRAME.remove();
			} else {
				FRAME.set(frame.outer);
			}
			return;
		}
		for (Frame f = top; f != null; f = f.outer) {
			if (f.outer == frame) {
				f.outer = frame.outer;
				return;
			}
		}
	}

	private static void writeBack(Store store, int slot, ItemStack snapshot, ItemStack result) {
		ItemStack live = store.get(slot);
		if (!ItemStack.matches(live, snapshot)) {
			// The slot changed through the owner's own menu during the action; keep that.
			return;
		}
		ItemStack out = result.isEmpty() ? ItemStack.EMPTY : result.copy();
		if (out.getCount() > ArtificeVault.MAX_STACK) {
			out = out.copyWithCount(ArtificeVault.MAX_STACK);
		}
		if (!ItemStack.matches(live, out)) {
			store.set(slot, out);
		}
	}

	/** The frame of {@code entity} on this thread, if one is open. */
	public static @Nullable Frame frame(LivingEntity entity) {
		if (OPEN_FRAMES.get() == 0 || !callerTrusted()) {
			return null;
		}
		return frameFor(entity);
	}

	/** The working Artifice stack of a frame (or the replacement the action produced). */
	public static ItemStack current(Frame frame) {
		return callerTrusted() ? frame.current() : ItemStack.EMPTY;
	}

	/** Records a vanilla main-hand write at a rewired call site (e.g. a filled bucket). */
	public static boolean capture(Frame frame, ItemStack stack) {
		if (frame.blank > 0) {
			return false; // blank hand: the write goes to the real (empty) hotbar slot
		}
		if (callerTrusted() && stack != frame.work) {
			frame.replacement = stack;
		}
		return true;
	}

	/**
	 * Right after a use/use-on/interact frame opens: when the action would use something up and the
	 * vanilla hotbar slot is empty, the whole action runs as an empty-hand action (a chest still
	 * opens, a villager still trades, nothing is placed or thrown).
	 */
	public static void gateConsumingUse(@Nullable Frame frame) {
		if (frame != null && frame.depth == 1 && blockedConsume(frame)) {
			frame.blank++;
		}
	}

	public static void enterScope(Frame frame) {
		if (callerTrusted()) {
			frame.scopes++;
			OPEN_SCOPES.incrementAndGet();
		}
	}

	public static void exitScope(Frame frame) {
		if (callerTrusted() && frame.scopes > 0) {
			frame.scopes--;
			OPEN_SCOPES.decrementAndGet();
		}
	}

	/** Main-hand read hook (end of {@code LivingEntity.getItemBySlot(MAINHAND)}). */
	public static ItemStack scopedMainHand(LivingEntity entity, ItemStack original) {
		if (OPEN_SCOPES.get() != 0) {
			Frame frame = frameFor(entity);
			if (frame != null && frame.scopes > 0) {
				// untrusted code on the path sees the real hand (or, for other mods' gameplay code, a
				// read-only view), never the Artifice stack itself
				if (scopeChainTrusted()) {
					return frame.current();
				}
				return classifyReader() == Reader.VIEW ? ArtificeView.of(frame.current()) : original;
			}
		}
		return logicalMainHand(entity, original);
	}

	/**
	 * Outside getter scopes: the selected Artifice stack (or the open frame's working stack) for
	 * trusted readers while Artifice is on; the real hotbar item for everyone else and inside
	 * {@linkplain #enterVisual visual} sections. An empty Artifice slot reads as an empty hand.
	 */
	private static ItemStack logicalMainHand(LivingEntity entity, ItemStack original) {
		if (!(entity instanceof Player player) || VISUAL.get()[0] > 0) {
			return original;
		}
		Frame frame = OPEN_FRAMES.get() != 0 ? frameFor(player) : null;
		Store store = frame != null ? frame.store : store(player);
		if (store == null || (frame == null && !store.active())) {
			return original;
		}
		int slot = frame != null ? frame.slot : store.selected();
		if (slot < 0 || slot >= ArtificeVault.SIZE) {
			return original;
		}
		Reader reader = classifyReader();
		if (reader == Reader.UNTRUSTED) {
			return original;
		}
		ItemStack live = frame != null ? frame.current() : store.get(slot);
		return reader == Reader.TRUSTED ? live : ArtificeView.of(live);
	}

	private static boolean artificeHandActive(Player player) {
		if (OPEN_FRAMES.get() != 0 && frameFor(player) != null) {
			return true;
		}
		Store store = store(player);
		return store != null && store.active();
	}

	/** Who receives a main-hand read (or makes a main-hand write). */
	enum Reader {
		/** Vanilla, this mod, and Item/Block/BlockEntity code (including other mods' subclasses): the real stack. */
		TRUSTED,
		/** Other mods' Entity subclasses and Fabric event listeners: a read-only {@link ArtificeView}. */
		VIEW,
		/** Anything else: the real hotbar item. */
		UNTRUSTED
	}

	/**
	 * True when the code that receives the main-hand stack is trusted. Frames that only pass the
	 * stack on (vanilla methods returning an {@link ItemStack}, {@link SlotAccess}, an
	 * {@code EnchantedItemInUse}, an Optional or a generic Object, e.g. {@code getMainHandItem},
	 * {@code getActiveItem}, {@code SlotAccess.get}) are skipped; the first frame that keeps the
	 * stack is judged. Another mod's mixin handler anywhere on that path makes it untrusted.
	 */
	private static Reader classifyReader() {
		return classify(false);
	}

	/**
	 * Walks the caller frames. Reads: frames that only pass the stack on are skipped and the first
	 * frame that keeps it is judged. Writes: the vanilla setter frames are skipped. A judged frame
	 * that is not trusted is still a {@link Reader#VIEW} when it is another mod's Entity subclass
	 * (a projectile or hook checking its owner's hand) or when a Fabric API event dispatcher is
	 * further down the stack (the frame is an event listener or something it called).
	 */
	private static Reader classify(boolean write) {
		return WALKER.walk(frames -> {
			var iterator = frames.iterator();
			boolean judgedUntrusted = false;
			while (iterator.hasNext()) {
				StackWalker.StackFrame frame = iterator.next();
				Class<?> type = frame.getDeclaringClass();
				if (type == Artifice.class) {
					continue;
				}
				String name = type.getName();
				if (judgedUntrusted) {
					if (name.startsWith("net.fabricmc.fabric.api.event.") || name.startsWith("net.fabricmc.fabric.impl.base.event.")) {
						return Reader.VIEW;
					}
					continue;
				}
				String method = frame.getMethodName();
				boolean vanilla = name.startsWith("net.minecraft.") || name.startsWith("java.") || name.startsWith("jdk.");
				if (write && vanilla && (method.contains("hh$") || method.equals("setItemSlot") || method.equals("setItemInHand"))) {
					continue;
				}
				if (isForeignMixinHandler(method) || !trustedForScope(type)) {
					if (!name.startsWith("net.minecraft.") && Entity.class.isAssignableFrom(type)) {
						return Reader.VIEW;
					}
					judgedUntrusted = true;
					continue;
				}
				if (!write && vanilla && passesStackOn(frame.getMethodType().returnType())) {
					continue;
				}
				return Reader.TRUSTED;
			}
			return Reader.UNTRUSTED;
		});
	}

	private static boolean passesStackOn(Class<?> returnType) {
		return returnType == ItemStack.class || returnType == Object.class || returnType == SlotAccess.class
				|| returnType == java.util.Optional.class || returnType.getName().equals("net.minecraft.world.item.enchantment.EnchantedItemInUse");
	}

	/** A handler method another mod's mixin merged into a vanilla class (this mod's contain "hh$"). */
	private static boolean isForeignMixinHandler(String method) {
		if (method.contains("hh$")) {
			return false;
		}
		if (method.startsWith("lambda$")) {
			method = method.substring("lambda$".length());
		}
		int dollar = method.indexOf('$');
		if (dollar <= 0) {
			return false;
		}
		String prefix = method.substring(0, dollar);
		return prefix.equals("handler") || prefix.equals("redirect") || prefix.equals("localvar") || prefix.equals("constant")
				|| prefix.startsWith("modify") || prefix.startsWith("wrap") || prefix.equals("md5");
	}

	/**
	 * Starts a visual section on this thread: main-hand reads return the real hotbar item. Only
	 * ever narrows what is exposed, so it needs no caller check. Always pair with {@link #exitVisual}.
	 */
	public static void enterVisual() {
		VISUAL.get()[0]++;
	}

	public static void exitVisual() {
		int[] depth = VISUAL.get();
		if (depth[0] > 0) {
			depth[0]--;
		}
	}

	/** Main-hand write hook (start of {@code LivingEntity.setItemSlot(MAINHAND, ...)}); true = swallow. */
	public static boolean scopedMainHandWrite(LivingEntity entity, ItemStack stack) {
		Frame frame = OPEN_SCOPES.get() == 0 ? null : frameFor(entity);
		if (frame == null || frame.scopes == 0) {
			// Code that is shown read-only views (other mods' entities, Fabric event listeners) can't
			// write the main hand of an Artifice user either: no disarm, and no hotbar loss.
			return entity instanceof Player player && artificeHandActive(player) && classify(true) == Reader.VIEW;
		}
		// Never touch the real hand while a scope is open. A trusted write of anything other than
		// the working stack replaces it (a filled bucket, an armor stand swap; EMPTY when the
		// working stack was handed over whole, e.g. onto an empty armor stand slot). Untrusted
		// writes are ignored.
		if (frame.blank > 0) {
			return false; // blank hand: the real (empty) hotbar slot takes the write
		}
		if (stack == frame.current() || !scopeChainTrusted()) {
			return true;
		}
		frame.replacement = stack;
		return true;
	}

	private static final Object USE_KEY = new Object();

	/** Only Artifice holds the key, so other code cannot clear or replace an entity's use state. */
	public static boolean isUseKey(Object key) {
		return key == USE_KEY;
	}

	private static @Nullable UseState getUse(LivingEntity entity) {
		return ((ArtificeUseHolder) entity).hh$artificeUse() instanceof UseState use ? use : null;
	}

	private static void setUse(LivingEntity entity, UseState use) {
		((ArtificeUseHolder) entity).hh$setArtificeUse(USE_KEY, use);
	}

	private static @Nullable UseState removeUse(LivingEntity entity) {
		UseState use = getUse(entity);
		((ArtificeUseHolder) entity).hh$setArtificeUse(USE_KEY, null);
		return use;
	}

	/** True while {@code entity} is using (drawing, eating, blocking with ...) an Artifice stack. */
	public static boolean isArtificeUse(LivingEntity entity) {
		return getUse(entity) != null;
	}

	/** Called at the lexical {@code getWeaponItem()} in {@code Player.attack}. */
	public static void armDynamicWeapon(Frame frame) {
		if (callerTrusted()) {
			frame.dynamicWeapon = true;
		}
	}

	/** {@code getWeaponItem()} during an Artifice attack: a fresh copy (damage sources, enchantments). */
	public static @Nullable ItemStack dynamicWeapon(LivingEntity entity) {
		if (OPEN_FRAMES.get() == 0) {
			return null;
		}
		Frame frame = frameFor(entity);
		return frame != null && frame.dynamicWeapon ? frame.current().copy() : null;
	}

	/** A copy of the selected Artifice stack when Artifice is on, else null. For checks only. */
	public static @Nullable ItemStack view(Player player) {
		Store store = store(player);
		if (store == null || !store.active()) {
			return null;
		}
		int slot = store.selected();
		return slot >= 0 && slot < ArtificeVault.SIZE ? store.get(slot).copy() : null;
	}

	public static boolean isActive(Player player) {
		Store store = store(player);
		return store != null && store.active();
	}

	/** Whether this stack has an Artifice-only effect (see {@link ArtificeItemEffects}). */
	public static boolean hasItemEffect(@Nullable ItemStack stack) {
		return ArtificeItemEffects.has(stack);
	}

	/**
	 * True while Artifice is on and the selected Artifice stack has an Artifice-only item effect: its
	 * clicks are effect intents, so vanilla attacking, breaking and using must not run. Read-only.
	 */
	public static boolean itemEffectActive(Player player) {
		return hasItemEffect(view(player));
	}

	/** True while the selected Artifice stack has a right-click-hold line ability (client sends its camera). */
	public static boolean cameraUse(Player player) {
		ItemStack stack = view(player);
		ArtificeItemEffect effect = stack == null ? null : ArtificeItemEffects.get(stack);
		return effect != null && effect.line() != null;
	}

	/** The cells the recovery compass treats as one structure with {@code pos} (client highlight). */
	public static java.util.List<net.minecraft.core.BlockPos> compassStructure(net.minecraft.world.level.BlockGetter level, net.minecraft.core.BlockPos pos) {
		return CompassStructures.cells(level, pos);
	}

	// ------------------------------------------------------------------------------------------
	// Packet-level substitution (server use / use-on)
	// ------------------------------------------------------------------------------------------

	/** In {@code handleUseItem(On)}: returns a view to gate on and remembers it as the marker. */
	public static ItemStack pendingView(Player player, InteractionHand hand, ItemStack original) {
		if (hand != InteractionHand.MAIN_HAND || !callerTrusted()) {
			return original;
		}
		ItemStack view = view(player);
		if (view == null) {
			return original;
		}
		PENDING_VIEW.set(view);
		return view;
	}

	public static void clearPending() {
		PENDING_VIEW.remove();
	}

	/** Whether a {@code gameMode.useItem(On)} call should run with the Artifice stack instead. */
	public static boolean shouldSubstitute(Player player, InteractionHand hand, ItemStack stack) {
		if (hand != InteractionHand.MAIN_HAND || !isActive(player)) {
			return false;
		}
		ItemStack pending = PENDING_VIEW.get();
		return (pending != null && pending == stack) || stack == player.getInventory().getSelectedItem() || stack == player.getMainHandItem();
	}

	// ------------------------------------------------------------------------------------------
	// Item use lifecycle (eating, drinking, bows, shields, ...)
	// ------------------------------------------------------------------------------------------

	private static final class UseState {
		int slot;
		final ItemStack stack;
		/** The item being used, kept because the stack itself may be used up (thrown, eaten). */
		final net.minecraft.world.item.Item item;
		@Nullable ItemStack snapshot;
		@Nullable ItemStack result;
		final Payment payment = new Payment();

		UseState(int slot, ItemStack stack) {
			this.slot = slot;
			this.stack = stack;
			this.item = stack.getItem();
		}
	}

	/** End of {@code startUsingItem}: if the stack being used is the Artifice working stack, track it. */
	public static void onStartUsing(LivingEntity entity, InteractionHand hand, ItemStack useItem) {
		if (OPEN_SCOPES.get() == 0 || hand != InteractionHand.MAIN_HAND || useItem.isEmpty()) {
			return;
		}
		Frame frame = frameFor(entity);
		if (frame == null || frame.scopes == 0 || useItem != frame.current() || !callerTrusted()) {
			return;
		}
		setUse(entity, new UseState(frame.slot, useItem));
	}

	/**
	 * Hand reads inside the use lifecycle ({@code updatingUsingItem}, {@code completeUsingItem},
	 * {@code releaseUsingItem}). Returns the in-use Artifice stack while it is still valid, EMPTY
	 * to make vanilla stop the use (Artifice toggled off, other slot selected, slot changed).
	 */
	public static ItemStack useHand(LivingEntity entity, InteractionHand hand, ItemStack original) {
		UseState use = getUse(entity);
		if (use == null || hand != InteractionHand.MAIN_HAND || !callerTrusted()) {
			return original;
		}
		if (use.snapshot == null) {
			return use.stack;
		}
		Store store = store(entity);
		if (store == null || !store.active() || store.selected() != use.slot || !ItemStack.matches(store.get(use.slot), use.snapshot)) {
			return ItemStack.EMPTY;
		}
		if (entity instanceof Player player && use.stack.has(net.minecraft.core.component.DataComponents.CONSUMABLE) && nothingToPayWith(player)) {
			return ItemStack.EMPTY; // eating / drinking needs a vanilla item to use up
		}
		return use.stack;
	}

	/** {@code completeUsingItem}'s {@code setItemInHand(hand, result)}; true = handled (hand untouched). */
	public static boolean captureUseResult(LivingEntity entity, InteractionHand hand, ItemStack result) {
		if (hand != InteractionHand.MAIN_HAND) {
			return false;
		}
		UseState use = getUse(entity);
		if (use == null || !callerTrusted()) {
			return false;
		}
		Frame frame = frameFor(entity);
		if (use.snapshot == null && frame != null) {
			frame.replacement = result;
		} else {
			use.result = result;
		}
		return true;
	}

	/** Start of {@code stopUsingItem}: write the in-use stack back to its Artifice slot. */
	public static void onStopUsing(LivingEntity entity) {
		if (!callerTrusted()) {
			return;
		}
		UseState use = removeUse(entity);
		if (use == null) {
			return;
		}
		Frame open = frameFor(entity);
		if (open == null || open.work != use.stack) {
			markOwned(use.stack, null);
		}
		if (use.snapshot == null) {
			return; // still inside the frame that started it; the frame writes back
		}
		Store store = store(entity);
		if (store != null) {
			ItemStack result = use.stack;
			if (use.result != null && use.result != use.stack && entity instanceof Player player) {
				result = settleReplacement(player, use.payment, use.stack, use.result);
			}
			writeBack(store, use.slot, use.snapshot, result);
		}
	}

	/** {@code getUseItem()} never hands out the in-use Artifice stack itself. */
	public static ItemStack useItemView(LivingEntity entity, ItemStack returned) {
		if (returned.isEmpty()) {
			return returned;
		}
		UseState use = getUse(entity);
		return use != null && use.stack == returned ? returned.copy() : returned;
	}

	/** {@code Inventory.removeItem(stack)} with the in-use Artifice stack (thrown trident): consume it. */
	public static boolean removeInUse(Player player, ItemStack stack) {
		UseState use = getUse(player);
		if (use == null || use.stack != stack || !callerTrusted()) {
			return false;
		}
		// The in-use Artifice stack is never removed; it is paid for like any other use-up.
		if (!use.payment.paid && !use.payment.unpaid) {
			pay(player, 1);
		}
		return true;
	}

	/**
	 * Server side: the Artifice slot of {@code owner}'s current use when {@code pickup} (a thrown
	 * weapon's pickup stack) is that item being thrown, else -1. Any item, any AbstractArrow.
	 */
	public static int thrownFromSlot(LivingEntity owner, ItemStack pickup) {
		if (owner.level().isClientSide() || pickup.isEmpty()) {
			return -1;
		}
		UseState use = getUse(owner);
		return use == null || !pickup.is(use.item) ? -1 : use.slot;
	}

	/**
	 * XP repair for every slot of {@code vault}: each damaged damageable item regains
	 * {@link ArtificeVault#REGEN_PER_TICK} durability per tick, and each point costs the owner one
	 * experience point (taken like {@code giveExperiencePoints(-1)}, so levels and the bar update).
	 * Nothing is repaired once the owner has no XP left; players with infinite materials (creative)
	 * repair for free. Kept in step with an ongoing use of one of its stacks: the live stack, the use
	 * snapshot and the in-use working stack are all repaired together (charged once), so the "slot
	 * still matches the snapshot" checks keep passing. Runs at server tick end, outside any action
	 * frame; a frame still open for this player (never expected) skips regen for that tick.
	 */
	static void regenTick(Player player, ArtificeVault vault) {
		if (OPEN_FRAMES.get() > 0 && frameFor(player) != null) {
			return;
		}
		boolean free = player.hasInfiniteMaterials();
		UseState use = getUse(player);
		for (int i = 0; i < ArtificeVault.SIZE; i++) {
			ItemStack live = vault.get(i);
			if (!ArtificeVault.canRegen(live)) {
				continue;
			}
			if (!free && !hasExperiencePoint(player)) {
				return;
			}
			boolean tracksUse = use != null && use.slot == i && use.snapshot != null && ItemStack.matches(live, use.snapshot);
			vault.regenSlot(i);
			if (tracksUse) {
				ArtificeVault.regen(use.snapshot);
				if (use.stack != live) {
					ArtificeVault.regen(use.stack);
				}
			}
			if (!free) {
				player.giveExperiencePoints(-ArtificeVault.REGEN_PER_TICK);
			}
		}
	}

	/** At least one experience point (a level, or progress worth a point within the current level). */
	static boolean hasExperiencePoint(Player player) {
		return player.experienceLevel > 0 || player.experienceProgress * player.getXpNeededForNextLevel() >= 0.999f;
	}

	static @Nullable Integer useSlot(LivingEntity entity) {
		UseState use = getUse(entity);
		return use == null ? null : use.slot;
	}

	// ------------------------------------------------------------------------------------------
	// Paying with the vanilla hotbar item (TIN-9): Artifice stacks are never used up
	// ------------------------------------------------------------------------------------------

	/** Raw sections: count changes on owned stacks apply for real (equip swaps hand the item over). */
	private static final ThreadLocal<int[]> RAW = ThreadLocal.withInitial(() -> new int[1]);

	static void markOwned(ItemStack stack, @Nullable Player owner) {
		if (!stack.isEmpty() || owner == null) {
			((ArtificeStackFlag) (Object) stack).hh$setArtificeOwner(USE_KEY, owner);
		}
	}

	/** The player whose Artifice action is using this exact stack object, or null. */
	public static @Nullable Player ownerOf(@Nullable ItemStack stack) {
		return stack == null ? null : ((ArtificeStackFlag) (Object) stack).hh$artificeOwner();
	}

	/** The real selected hotbar item (never the logical main hand). */
	static ItemStack vanillaItem(Player player) {
		return player.getInventory().getSelectedItem();
	}

	/**
	 * True when a consuming Artifice action has nothing to pay with: the player has no orbiting ITEM (see
	 * {@link BeaconServer}). Orbiting magnetic items are the only ammunition and payment of every
	 * Artifice consumable; the normal hotbar and inventory never pay.
	 */
	static boolean nothingToPayWith(Player player) {
		return !canPay(player);
	}

	/** Whether the player has at least one orbiting item to pay with (server: the real store; client: the synced mirror). */
	static boolean canPay(Player player) {
		return !peekOrbiterItem(player).isEmpty();
	}

	/**
	 * The orbiting item that will pay for the next consumption (chosen at random among the player's item
	 * orbiters, then kept until it is used, so what is shown and what is consumed agree), or EMPTY. A copy.
	 */
	static ItemStack peekOrbiterItem(Player player) {
		if (player instanceof ServerPlayer serverPlayer) {
			dev.g1ee.hearthandheritage.heritage.artifice.beacon.Orbiter orbiter = BeaconServer.peekItemOrbiter(serverPlayer);
			return orbiter == null ? ItemStack.EMPTY : orbiter.stack().copyWithCount(1);
		}
		ArtificeClientBridge bridge = clientBridge;
		return player.level().isClientSide() && bridge != null && bridge.isLocalArtifice(player) ? bridge.peekItemOrbiter() : ItemStack.EMPTY;
	}

	/**
	 * Whether using this stack is expected to use something up. Generic, component-based (works for
	 * modded items): anything with a {@code CONSUMABLE} component is; damageable/unbreakable items
	 * (tools, weapons, armor, shields, bows, tridents, rods) and charge-style uses (use duration
	 * without CONSUMABLE: spyglass, horn) are not; Artifice item effects (recovery compass) are not;
	 * everything else (blocks, buckets, throwables, bone meal, spawn eggs, fireworks, ...) is.
	 */
	public static boolean predictedConsuming(ItemStack stack, LivingEntity user) {
		if (stack.isEmpty() || hasItemEffect(stack)) {
			return false;
		}
		if (stack.has(net.minecraft.core.component.DataComponents.CONSUMABLE)) {
			return true;
		}
		if (stack.has(net.minecraft.core.component.DataComponents.MAX_DAMAGE) || stack.has(net.minecraft.core.component.DataComponents.UNBREAKABLE)) {
			return false;
		}
		return stack.getUseDuration(user) <= 0;
	}

	/**
	 * At an item/block use call site inside a frame: true when this would be a consuming Artifice
	 * action with an empty vanilla hotbar slot, so the call site acts as if the hand were empty.
	 */
	public static boolean blockedConsume(@Nullable Frame frame) {
		if (frame == null || frame.blank > 0 || !callerTrusted()) {
			return false;
		}
		return predictedConsuming(frame.work, frame.player) && nothingToPayWith(frame.player);
	}

	/** Starts a blank-hand section: the frame's main hand reads as EMPTY and writes are ignored. */
	public static void enterBlank(Frame frame) {
		if (callerTrusted()) {
			frame.blank++;
		}
	}

	public static void exitBlank(Frame frame) {
		if (callerTrusted() && frame.blank > 0) {
			frame.blank--;
		}
	}

	/** Marks the frame's replacement as a hand-over (entity interaction, equipment swap). */
	public static void markTransfer(Frame frame) {
		if (callerTrusted()) {
			frame.transfer = true;
		}
	}

	public static void enterRaw() {
		if (callerTrusted()) {
			RAW.get()[0]++;
		}
	}

	public static void exitRaw() {
		int[] depth = RAW.get();
		if (depth[0] > 0 && callerTrusted()) {
			depth[0]--;
		}
	}

	/**
	 * {@code ItemStack.setCount} on an owned stack. A lower count is paid by the vanilla item
	 * instead and the owned stack keeps its count (true = cancel the set). Higher counts and raw
	 * sections pass through.
	 */
	public static boolean redirectCount(ItemStack stack, Player owner, int oldCount, int newCount) {
		if (newCount >= oldCount || RAW.get()[0] > 0) {
			return false;
		}
		pay(owner, oldCount - newCount);
		return true;
	}

	/** {@code ItemStack.setDamageValue} on an owned stack: losing durability is a no-op (true = cancel). */
	public static boolean blocksWear(ItemStack stack, int value) {
		return value > stack.getDamageValue() && RAW.get()[0] == 0;
	}

	private static java.util.List<Payment> payments(Player player) {
		java.util.List<Payment> out = new java.util.ArrayList<>(2);
		Frame frame = OPEN_FRAMES.get() != 0 ? frameFor(player) : null;
		if (frame != null) {
			out.add(frame.payment);
		}
		UseState use = getUse(player);
		if (use != null) {
			out.add(use.payment);
		}
		return out;
	}

	/**
	 * Uses up {@code amount} orbiting items of the owner (one random item orbiter each; none with
	 * infinite materials, like vanilla creative, which still needs one to exist). The consumed orbiter
	 * flies to the player's hand and vanishes. Nothing is left over: no remainder item.
	 */
	static void pay(Player player, int amount) {
		java.util.List<Payment> payments = payments(player);
		if (!canPay(player)) {
			for (Payment p : payments) {
				p.unpaid = true;
			}
			return;
		}
		if (player.hasInfiniteMaterials()) {
			for (Payment p : payments) {
				p.paid = true;
			}
			return;
		}
		ItemStack last = ItemStack.EMPTY;
		if (player instanceof ServerPlayer serverPlayer) {
			for (int i = 0; i < amount; i++) {
				dev.g1ee.hearthandheritage.heritage.artifice.beacon.Orbiter orbiter = BeaconServer.takeItemOrbiter(serverPlayer);
				if (orbiter == null) {
					break;
				}
				last = orbiter.stack().copyWithCount(1);
			}
			if (last.isEmpty()) {
				for (Payment p : payments) {
					p.unpaid = true;
				}
				return;
			}
		}
		for (Payment p : payments) {
			p.paid = true;
			p.lastPaid = last.isEmpty() ? null : last;
		}
	}

	/** An item's leftover after being used up: its use remainder, else its crafting remainder. */
	static ItemStack remainderOf(ItemStack stack) {
		net.minecraft.world.item.component.UseRemainder use = stack.get(net.minecraft.core.component.DataComponents.USE_REMAINDER);
		if (use != null) {
			return use.convertInto().create();
		}
		net.minecraft.world.item.ItemStackTemplate crafting = stack.getItem().getCraftingRemainder();
		return crafting == null ? ItemStack.EMPTY : crafting.create();
	}

	private static boolean isRemainderOf(ItemStack owned, ItemStack candidate) {
		if (candidate.isEmpty()) {
			return true;
		}
		ItemStack remainder = remainderOf(owned);
		return !remainder.isEmpty() && candidate.is(remainder.getItem());
	}

	/** A use-up that replaced the Artifice stack: pay once, keep the Artifice stack, keep only a real product. */
	private static ItemStack settleReplacement(Player player, Payment payment, ItemStack owned, ItemStack replacement) {
		if (!payment.paid && !payment.unpaid) {
			pay(player, 1);
		}
		if (!player.level().isClientSide() && !isRemainderOf(owned, replacement)) {
			ItemStack product = replacement.copy();
			if (!player.getInventory().add(product)) {
				player.drop(product, false);
			}
		}
		return owned;
	}

	/**
	 * {@code ItemUtils.createFilledResult} with an owned stack: when the "filled" result is only the
	 * Artifice item's own remainder (the bucket an Artifice water bucket leaves), the vanilla item
	 * pays and nothing is handed out; returns the stack to keep in hand, or null for vanilla.
	 */
	public static @Nullable ItemStack filledResult(ItemStack stack, Player player, ItemStack filled) {
		if (ownerOf(stack) != player || !isRemainderOf(stack, filled)) {
			return null;
		}
		stack.consume(1, player);
		return stack;
	}

	/**
	 * {@code Player.getProjectile(weapon)} for an owned weapon (Artifice bow, crossbow, modded
	 * launcher): the ammo is one of the player's orbiting items (any magnetic item works, it only has to
	 * exist); EMPTY when there is none. The returned stack is an owned copy, so the weapon using it up
	 * consumes one orbiter ({@link #pay}). Null = not an Artifice weapon.
	 */
	public static @Nullable ItemStack ammoFor(Player player, ItemStack weapon) {
		if (ownerOf(weapon) != player) {
			return null;
		}
		ItemStack ammo = peekOrbiterItem(player);
		if (ammo.isEmpty()) {
			return ItemStack.EMPTY;
		}
		markOwned(ammo, player);
		return ammo;
	}

	/**
	 * A thrown item projectile is being given {@code source}: when that is an owned Artifice stack,
	 * the one-item copy the projectile should <em>show</em> (the orbiting item that pays for it), else null.
	 */
	public static @Nullable ItemStack thrownDisplay(ItemStack source) {
		Player owner = ownerOf(source);
		if (owner == null) {
			return null;
		}
		ItemStack shown = peekOrbiterItem(owner);
		if (!shown.isEmpty()) {
			return shown;
		}
		for (Payment p : payments(owner)) {
			if (p.lastPaid != null) {
				return p.lastPaid.copy();
			}
		}
		return null;
	}

	/**
	 * An {@code AbstractArrow} was just created by {@code owner} with {@code pickup}. When it is the
	 * Artifice item itself being thrown (a trident, a modded thrown weapon), returns the vanilla
	 * item that paid for it (the projectile shows it and gives it back on pickup / Loyalty return),
	 * or in creative (nothing paid) the vanilla item it shows; else null.
	 */
	public static @Nullable ItemStack thrownWeaponShown(Player player, ItemStack pickup) {
		if (pickup.isEmpty()) {
			return null;
		}
		UseState use = getUse(player);
		Frame frame = OPEN_FRAMES.get() != 0 ? frameFor(player) : null;
		boolean artificeItem = (use != null && pickup.is(use.item)) || (frame != null && pickup.is(frame.work.getItem()));
		if (!artificeItem) {
			return null;
		}
		for (Payment p : payments(player)) {
			if (p.lastPaid != null) {
				ItemStack paid = p.lastPaid;
				p.lastPaid = null;
				return paid;
			}
		}
		ItemStack shown = peekOrbiterItem(player);
		return player.hasInfiniteMaterials() && !shown.isEmpty() ? shown : null;
	}

	/** True while {@code owner} is in an Artifice action (frame or use). */
	public static boolean inArtificeAction(LivingEntity owner) {
		return (OPEN_FRAMES.get() != 0 && frameFor(owner) != null) || getUse(owner) != null;
	}

	/**
	 * {@code ServerLevel.addFreshEntity}: a projectile owned by a player whose current Artifice
	 * action tried to use something up with nothing to pay with is not spawned (an Artifice trident
	 * thrown with an empty vanilla hotbar slot). Riptide, melee and other non-consuming actions
	 * never get here.
	 */
	public static boolean vetoUnpaidProjectile(Entity entity) {
		if (!(entity instanceof net.minecraft.world.entity.projectile.Projectile projectile) || !(projectile.getOwner() instanceof Player player)) {
			return false;
		}
		for (Payment p : payments(player)) {
			if (p.unpaid && !p.paid) {
				return true;
			}
		}
		return false;
	}

	/**
	 * {@code checkTotemDeathProtection}'s main-hand read: an Artifice death-protection item (totem,
	 * modded totem with the component) protects only when the vanilla item can pay for it. Returns
	 * an owned copy (the shrink that follows pays with the vanilla item) or EMPTY; null = vanilla.
	 */
	public static @Nullable ItemStack deathProtectionHand(LivingEntity entity, ItemStack read) {
		if (!(entity instanceof ServerPlayer player) || !callerTrusted() || !read.has(net.minecraft.core.component.DataComponents.DEATH_PROTECTION)) {
			return null;
		}
		ItemStack view = view(player);
		if (view == null || !ItemStack.matches(view, read) || read == vanillaItem(player)) {
			return null;
		}
		if (nothingToPayWith(player) && !player.hasInfiniteMaterials()) {
			return ItemStack.EMPTY;
		}
		ItemStack owned = read.copy();
		markOwned(owned, player);
		return owned;
	}

	// ------------------------------------------------------------------------------------------
	// Menu click scope (the owner's own inventory clicks)
	// ------------------------------------------------------------------------------------------

	public static boolean enterClick(AbstractContainerMenu menu, Player player) {
		if (player.level().isClientSide() || menu != player.inventoryMenu || CLICK_SCOPE.get() != null || !callerTrusted()) {
			return false;
		}
		if (!(player instanceof ServerPlayer serverPlayer) || ArtificeServer.vault(serverPlayer) == null) {
			return false;
		}
		CLICK_SCOPE.set(player);
		return true;
	}

	public static void exitClick() {
		if (callerTrusted()) {
			CLICK_SCOPE.remove();
		}
	}

	static boolean inClick(Player player) {
		return CLICK_SCOPE.get() == player;
	}

	// ------------------------------------------------------------------------------------------
	// Ticking
	// ------------------------------------------------------------------------------------------

	/** End of the server-side equipment check: keep main-hand attributes on the Artifice stack. */
	public static void afterEquipmentUpdates(LivingEntity entity) {
		if (entity instanceof ServerPlayer player && callerTrusted()) {
			ArtificeServer.updateAttributes(player);
		}
	}
}

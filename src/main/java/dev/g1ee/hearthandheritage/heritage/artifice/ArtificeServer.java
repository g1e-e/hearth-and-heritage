package dev.g1ee.hearthandheritage.heritage.artifice;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import dev.g1ee.hearthandheritage.network.ArtificeEffectPayload;
import dev.g1ee.hearthandheritage.network.ArtificeSelectPayload;
import dev.g1ee.hearthandheritage.network.CompassSelectionPayload;
import dev.g1ee.hearthandheritage.network.ArtificeTogglePayload;
import dev.g1ee.hearthandheritage.network.HeritageSyncPayload;
import dev.g1ee.hearthandheritage.network.ArtificeCameraPayload;
import dev.g1ee.hearthandheritage.platform.Net;
import dev.g1ee.hearthandheritage.platform.PlayerData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * Server side of Artifice: attachments, owner assignment, packets, sync and attributes.
 * Package-private; the only public way in is {@link #init()} (idempotent).
 */
public final class ArtificeServer {
	/**
	 * A player's private Artifice stacks: the owner's real vault, or an operator's own separate vault
	 * when they choose Artifice. Persistent, survives death, never removed. Keyed per player (it is an
	 * attachment on that player), so no player can ever reach another player's vault.
	 */
	private static final PlayerData.Key<ArtificeVault> VAULT = PlayerData.persistent("artifice", ArtificeVault.CODEC, ArtificeVault::new);

	private static boolean initialized;

	private ArtificeServer() {
	}

	public static synchronized void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		ArtificeView.init();
		dev.g1ee.hearthandheritage.platform.ModRegistries.sound("compass.teleport", () -> RecoveryCompassEffect.TELEPORT_SOUND);
		dev.g1ee.hearthandheritage.platform.ModRegistries.sound("compass.deactivate", () -> RecoveryCompassEffect.DEACTIVATE_SOUND);
		dev.g1ee.hearthandheritage.platform.ModRegistries.sound("compass.activate", () -> RecoveryCompassEffect.ACTIVATE_SOUND);

		Net.clientbound(HeritageSyncPayload.TYPE, HeritageSyncPayload.CODEC);
		Net.clientbound(CompassSelectionPayload.TYPE, CompassSelectionPayload.CODEC);
		ArtificeItemEffects.bootstrap();
		BeaconServer.init();
		BeaconSettings.init();

		Net.serverbound(ArtificeTogglePayload.TYPE, ArtificeTogglePayload.CODEC, (payload, player) -> onToggle(player, payload.active()));
		Net.serverbound(ArtificeSelectPayload.TYPE, ArtificeSelectPayload.CODEC, (payload, player) -> onSelect(player, payload.slot()));
		Net.serverbound(ArtificeEffectPayload.TYPE, ArtificeEffectPayload.CODEC, (payload, player) -> onEffect(player, payload, true));
		Net.serverbound(ArtificeCameraPayload.TYPE, ArtificeCameraPayload.CODEC, ArtificeServer::onCameraPayload);

		ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> effectsJoin(player));

		ServerPlayerEvents.JOIN.register(ArtificeServer::onJoin);
		ServerPlayerEvents.COPY_FROM.register(ArtificeServer::onCopy);
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
			ArtificeVault respawned = vault(newPlayer);
			if (respawned != null) {
				respawned.relocateOverflow(newPlayer);
			}
			sync(newPlayer);
			effectsJoin(newPlayer);
		});
		// End of every server tick, in the same order as before.
		ServerTickEvents.END_SERVER_TICK.register(ArtificeServer::endServerTick);
		// Recovery compass: death save (cancels the death, before totems).
		ServerLivingEntityEvents.ALLOW_DEATH.register(ArtificeServer::allowDeath);
		// Line abilities: a chunk leaving full status or unloading gets its temporary blocks restored.
		ServerChunkEvents.FULL_CHUNK_STATUS_CHANGE.register((level, chunk, oldStatus, newStatus) -> {
			if (newStatus == FullChunkStatus.INACCESSIBLE) {
				ArtificeLineAbility.onChunkGone(level, chunk);
			}
		});
		ServerChunkEvents.CHUNK_UNLOAD.register(ArtificeLineAbility::onChunkGone);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> ArtificeLineAbility.restoreAll());
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> ArtificeLineAbility.forget(handler.player));
		// Temporary line blocks are unbreakable (server side; the client gets the block back).
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> !ArtificeLineAbility.isTemporary(level, pos));
	}

	private static void endServerTick(MinecraftServer server) {
		boolean flushRegen = server.getTickCount() % ArtificeVault.REGEN_SYNC_INTERVAL == 0;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			regenTick(player);
			effectsValidate(player);
			ArtificeVault vault = vault(player);
			if (vault != null && vault.hasOverflow()) {
				vault.relocateOverflow(player);
			}
			if (vault != null && (vault.dirty || vault.changedSinceSync() || (flushRegen && vault.regenPending))) {
				sync(player);
			}
		}
		// Compass teleport sounds queued during the previous tick play now (1-tick delay).
		RecoveryCompassEffect.flushTeleportSounds(server);
		// Recovery compass: 60 second death-save cooldown.
		RecoveryCompassEffect.tickCooldowns(server);
		// Line abilities: movement, temporary blocks and their cleanup.
		ArtificeLineAbility.tick(server);
		CURRENT_TICK_END = server.getTickCount();
	}

	/**
	 * ServerLivingEntityEvents.ALLOW_DEATH: a living entity took fatal damage, before totems. False = the
	 * recovery compass saved the player (the death is cancelled).
	 */
	public static boolean allowDeath(LivingEntity entity, DamageSource source, float amount) {
		return RecoveryCompassEffect.allowDeath(entity, source, amount);
	}

	/** BlockStateMixin: true = keep the state (the neighbour at {@code neighbourPos} is a temporary block). */
	public static boolean suppressShapeUpdate(net.minecraft.world.level.LevelReader level, net.minecraft.core.BlockPos neighbourPos) {
		return ArtificeLineAbility.suppressShapeUpdate(level, neighbourPos);
	}

	/** BlockStateMixin: true = this upper half survives (its lower half is a temporary block). */
	public static boolean keepsSurviving(net.minecraft.world.level.block.state.BlockState state, net.minecraft.world.level.LevelReader level, net.minecraft.core.BlockPos pos) {
		return ArtificeLineAbility.keepsSurviving(state, level, pos);
	}

	private static void onCameraPayload(ArtificeCameraPayload payload, ServerPlayer player) {
		onCamera(player, payload);
	}

	/**
	 * The player's own vault, or null. Checked on every access. Allowed only for:
	 * <ul>
	 *   <li>the Artifice owner holding the Artifice heritage (their real vault), or</li>
	 *   <li>a player who is an operator right now (live permission check), holds the Operator heritage
	 *       and chose Artifice in the heritage menu (their own vault; the owner's real vault for the owner).</li>
	 * </ul>
	 */
	static @Nullable ArtificeVault vault(ServerPlayer player) {
		if (player instanceof FakePlayer) {
			return null;
		}
		Identifier own = HeritageServer.heritage(player);
		boolean allowed;
		if (Heritages.ARTIFICE.id().equals(own)) {
			allowed = ArtificeOwnership.isOwner(player);
		} else if (Heritages.OPERATOR.id().equals(own)) {
			allowed = Heritages.ARTIFICE.id().equals(HeritageServer.operatorChoice(player)) && HeritageServer.isOperator(player);
		} else {
			allowed = false;
		}
		return allowed ? VAULT.getOrCreate(player) : null;
	}

	/** Whether this player is the Artifice owner (read-only). */
	public static boolean isArtificeOwner(ServerPlayer player) {
		return ArtificeOwnership.isOwner(player);
	}

	/**
	 * Turns Artifice off cleanly (as if the player pressed Activate Ability) before the player's heritage
	 * changes: stops an Artifice use (writing it back), restores hotbar attributes. The vault itself is
	 * kept. Only this mod's own code may call it.
	 */
	public static void deactivate(ServerPlayer player) {
		if (!calledByThisMod()) {
			return;
		}
		ArtificeVault vault = vault(player);
		if (vault != null && vault.active) {
			onToggle(player, false);
		}
		ArtificeVault stored = VAULT.get(player);
		if (stored != null) {
			stored.active = false;
			stored.dirty = true;
		}
	}

	private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

	private static boolean calledByThisMod() {
		Class<?> caller = WALKER.walk(frames -> frames.skip(2).findFirst()).map(StackWalker.StackFrame::getDeclaringClass).orElse(null);
		if (caller != null && caller.getName().startsWith("dev.g1ee.hearthandheritage.")) {
			return true;
		}
		HearthAndHeritage.LOGGER.warn("Ignored ArtificeServer.deactivate from untrusted code: {}", caller);
		return false;
	}

	/**
	 * Durability regen, every server tick, for the player's stored vault (the owner's, or an operator's
	 * own), whether Artifice is toggled on or off and even while the player currently has no Artifice
	 * access. Online players only: an offline player's vault is not loaded, so it does not tick.
	 */
	static void regenTick(ServerPlayer player) {
		if (player instanceof FakePlayer) {
			return;
		}
		ArtificeVault stored = VAULT.get(player);
		if (stored != null) {
			Artifice.regenTick(player, stored);
		}
	}

	/** Whether the player's stored Artifice vault holds {@code item} in any slot (raw stored data, no access check). */
	static boolean vaultHolds(ServerPlayer player, net.minecraft.world.item.Item item) {
		ArtificeVault stored = VAULT.get(player);
		if (stored == null) {
			return false;
		}
		for (int i = 0; i < ArtificeVault.SIZE; i++) {
			if (stored.get(i).is(item)) {
				return true;
			}
		}
		return false;
	}

	/** Whether the player may use Artifice and the SELECTED Artifice slot (active or not) holds {@code item}. */
	static boolean selectedHolds(ServerPlayer player, net.minecraft.world.item.Item item) {
		ArtificeVault vault = vault(player);
		return vault != null && vault.get(vault.selected).is(item);
	}

	/** Whether Artifice is on for the player and the selected Artifice stack's effect is {@code effect}. */
	static boolean activeEffect(ServerPlayer player, Class<? extends ArtificeItemEffect> effect) {
		ArtificeVault vault = vault(player);
		return vault != null && vault.active && effect.isInstance(ArtificeItemEffects.get(vault.get(vault.selected)));
	}

	static boolean hasArtifice(ServerPlayer player) {
		return vault(player) != null;
	}

	private static void onJoin(ServerPlayer player) {
		ArtificeVault vault = VAULT.get(player);
		if (vault != null) {
			vault.active = false;
			vault.resetTransientState();
			vault.relocateOverflow(player);
		}
		effectsJoin(player);
	}

	/**
	 * Tells every Artifice item effect that is not the player's active one (Artifice on, its item
	 * selected) to drop its transient state, e.g. the recovery compass selection.
	 */
	static void effectsValidate(ServerPlayer player) {
		ArtificeVault vault = vault(player);
		ArtificeItemEffect active = vault != null && vault.active ? ArtificeItemEffects.get(vault.get(vault.selected)) : null;
		for (ArtificeItemEffect effect : ArtificeItemEffects.all()) {
			if (effect != active) {
				effect.onInactive(player);
			}
		}
	}

	/** Lets every Artifice item effect resync its client-side feedback (players with Artifice only). */
	private static void effectsJoin(ServerPlayer player) {
		if (vault(player) == null) {
			return;
		}
		for (ArtificeItemEffect effect : ArtificeItemEffects.all()) {
			effect.onJoin(player);
		}
	}

	/**
	 * An Artifice item effect click from the client. Validated here, server-side: the player has
	 * Artifice access, Artifice is toggled on, the selected Artifice stack has an effect, and the player
	 * is not a spectator. Right clicks from the network are rate limited.
	 */
	private static void onEffect(ServerPlayer player, ArtificeEffectPayload payload, boolean fromNetwork) {
		ArtificeVault vault = vault(player);
		if (vault == null) {
			HearthAndHeritage.LOGGER.warn("Rejected Artifice effect from {} (no Artifice access)", player.getPlainTextName());
			return;
		}
		if (!vault.active || player.isSpectator() || !player.isAlive()) {
			return;
		}
		ArtificeItemEffect effect = ArtificeItemEffects.get(vault.get(vault.selected));
		if (effect == null) {
			return;
		}
		ArtificeItemEffect.ArtificeLook look = ArtificeItemEffect.ArtificeLook.of(payload.yRot(), payload.xRot(), payload.hit());
		switch (payload.action()) {
			case ArtificeEffectPayload.ATTACK -> effect.onAttack(player, look);
			case ArtificeEffectPayload.USE -> {
				if (fromNetwork && effect instanceof RecoveryCompassEffect) {
					CompassState state = RecoveryCompassEffect.state(player);
					long now = player.level().getGameTime();
					if (now >= state.lastUse && now - state.lastUse < RecoveryCompassEffect.USE_COOLDOWN_TICKS) {
						return;
					}
					state.lastUse = now;
				}
				effect.onUse(player, look);
			}
			default -> HearthAndHeritage.LOGGER.warn("Rejected unknown Artifice effect action {} from {}", payload.action(), player.getPlainTextName());
		}
	}

	/** A camera-based Artifice ability (line hold). Validated here like {@link #onEffect}. */
	private static void onCamera(ServerPlayer player, dev.g1ee.hearthandheritage.network.ArtificeCameraPayload payload) {
		if (payload.action() == dev.g1ee.hearthandheritage.network.ArtificeCameraPayload.LINE_STOP) {
			ArtificeLineAbility.stop(player);
			return;
		}
		ArtificeVault vault = vault(player);
		if (vault == null) {
			HearthAndHeritage.LOGGER.warn("Rejected Artifice camera action from {} (no Artifice access)", player.getPlainTextName());
			return;
		}
		if (!vault.active || player.isSpectator() || !player.isAlive()) {
			return;
		}
		ArtificeItemEffect effect = ArtificeItemEffects.get(vault.get(vault.selected));
		if (effect == null) {
			return;
		}
		switch (payload.action()) {
			case dev.g1ee.hearthandheritage.network.ArtificeCameraPayload.LINE_START -> {
				ArtificeLineAbility line = effect.line();
				if (line != null) {
					line.start(player, payload.eye(), payload.look());
				}
			}
			case dev.g1ee.hearthandheritage.network.ArtificeCameraPayload.LINE_HOLD -> ArtificeLineAbility.hold(player, payload.eye(), payload.look());
			default -> HearthAndHeritage.LOGGER.warn("Rejected unknown Artifice camera action {} from {}", payload.action(), player.getPlainTextName());
		}
	}

	/** The tick count of the last finished END_SERVER_TICK (to tell whether this tick's placement already ran). */
	static int CURRENT_TICK_END = -1;

	/** Re-runs the same heritage assignment as joining. Used by GameTests after a test-only owner grant. */
	static void assign(ServerPlayer player) {
		HeritageServer.joinForTest(player);
	}

	private static void onCopy(ServerPlayer oldPlayer, ServerPlayer newPlayer, boolean alive) {
		// Fabric copies the vault (copyOnDeath). Re-copy defensively in case another mod
		// changes the order, then reset the per-entity state for the new player entity.
		ArtificeVault oldVault = VAULT.get(oldPlayer);
		if (oldVault != null && VAULT.get(newPlayer) == null) {
			VAULT.set(newPlayer, oldVault);
		}
		ArtificeVault vault = VAULT.get(newPlayer);
		if (vault != null) {
			vault.resetTransientState();
		}
	}

	private static void onToggle(ServerPlayer player, boolean active) {
		ArtificeVault vault = vault(player);
		if (vault == null) {
			HearthAndHeritage.LOGGER.warn("Rejected Artifice toggle from {} (no Artifice access)", player.getPlainTextName());
			return;
		}
		vault.active = active;
		vault.dirty = true;
		if (Artifice.useSlot(player) != null) {
			player.stopUsingItem();
		}
		player.resetAttackStrengthTicker();
		updateAttributes(player);
		effectsValidate(player);
	}

	private static void onSelect(ServerPlayer player, int slot) {
		if (slot < 0 || slot >= ArtificeVault.SIZE) {
			HearthAndHeritage.LOGGER.warn("Rejected out-of-range Artifice slot {} from {}", slot, player.getPlainTextName());
			return;
		}
		ArtificeVault vault = vault(player);
		if (vault == null) {
			HearthAndHeritage.LOGGER.warn("Rejected Artifice slot selection from {} (no Artifice access)", player.getPlainTextName());
			return;
		}
		if (vault.selected == slot) {
			return;
		}
		vault.selected = slot;
		vault.dirty = true;
		Integer using = Artifice.useSlot(player);
		if (using != null && using != slot) {
			player.stopUsingItem();
		}
		if (vault.active) {
			player.resetAttackStrengthTicker();
		}
		updateAttributes(player);
		effectsValidate(player);
	}

	/**
	 * Sends the player their own heritage state. Artifice data (the player's own vault) is only included
	 * when {@link #vault} allows it. Safe to call any time; it only reads state.
	 */
	public static void sync(ServerPlayer player) {
		ArtificeVault vault = vault(player);
		Identifier heritage = HeritageServer.heritage(player);
		boolean operator = Heritages.OPERATOR.id().equals(heritage);
		Optional<Integer> tier = operator ? Optional.of(Heritages.OPERATOR_TIER.number()) : Optional.empty();
		Optional<Identifier> chosen = operator ? Optional.ofNullable(HeritageServer.operatorChoice(player)) : Optional.empty();
		HeritageSyncPayload payload;
		if (vault != null) {
			vault.dirty = false;
			vault.markSynced();
			payload = new HeritageSyncPayload(Optional.ofNullable(heritage), tier, chosen, vault.active, vault.selected, vault.copies());
		} else {
			// No Artifice access: never send Artifice data, and never report Artifice as the player's heritage.
			Optional<Identifier> id = heritage == null || heritage.equals(Heritages.ARTIFICE.id()) ? Optional.empty() : Optional.of(heritage);
			Optional<Identifier> choice = chosen.filter(c -> !c.equals(Heritages.ARTIFICE.id()));
			payload = new HeritageSyncPayload(id, tier, choice, false, 0, List.of());
		}
		if (player.connection != null && Net.canSend(player, HeritageSyncPayload.TYPE)) {
			Net.send(player, payload);
		}
	}

	// ------------------------------------------------------------------------------------------
	// Attributes: while Artifice is on, the main-hand attribute modifiers (attack damage/speed,
	// mining efficiency, ...) come from the selected Artifice stack instead of the hotbar item.
	// ------------------------------------------------------------------------------------------

	// ------------------------------------------------------------------------------------------
	// Thrown tridents coming back: a trident thrown from an Artifice slot returns to the vault.
	// ------------------------------------------------------------------------------------------

	/**
	 * Called only from this mod's {@code AbstractArrow} pickup hooks (any AbstractArrow subclass,
	 * vanilla or modded, thrown from an Artifice slot) with its pickup stack. Returning to the owner (Loyalty or any enchantment with the trident_return_acceleration effect): the slot it was thrown from, else the first empty
	 * slot. Ordinary pickup: the slot it was thrown from if empty. Returns false (vanilla then puts
	 * it in the inventory) when that is not possible or the player is not the thrower/owner.
	 */
	public static boolean returnThrown(ServerPlayer player, java.util.@Nullable UUID thrower, int slot, ItemStack stack, boolean loyalty) {
		if (!calledFromPickupHook() || thrower == null || !thrower.equals(player.getUUID()) || slot < 0 || slot >= ArtificeVault.SIZE || stack.isEmpty()) {
			return false;
		}
		ArtificeVault vault = vault(player);
		if (vault == null) {
			return false;
		}
		int target = -1;
		if (vault.get(slot).isEmpty()) {
			target = slot;
		} else if (loyalty) {
			for (int i = 0; i < ArtificeVault.SIZE; i++) {
				if (vault.get(i).isEmpty()) {
					target = i;
					break;
				}
			}
		}
		if (target < 0) {
			return false;
		}
		vault.set(target, stack.copy());
		stack.setCount(0);
		updateAttributes(player);
		return true;
	}

	private static boolean calledFromPickupHook() {
		return WALKER.walk(frames -> frames.skip(2).findFirst()).map(frame ->
				frame.getMethodName().contains("hh$")
						&& net.minecraft.world.entity.projectile.arrow.AbstractArrow.class.isAssignableFrom(frame.getDeclaringClass())).orElse(false);
	}

	static void updateAttributes(ServerPlayer player) {
		ArtificeVault vault = vault(player);
		if (vault == null) {
			return;
		}
		ItemStack hotbar = player.getInventory().getSelectedItem(); // the real hotbar item, not the logical main hand
		boolean hotbarChanged = !ItemStack.matches(hotbar, vault.attributesHotbar);
		if (vault.active) {
			ItemStack target = vault.get(vault.selected);
			if (vault.attributesApplied == null || hotbarChanged || !ItemStack.matches(target, vault.attributesApplied)) {
				removeModifiers(player, hotbar);
				if (vault.attributesApplied != null) {
					removeModifiers(player, vault.attributesApplied);
				}
				addModifiers(player, target);
				vault.attributesApplied = target.copy();
				vault.attributesHotbar = hotbar.copy();
			}
		} else if (vault.attributesApplied != null) {
			removeModifiers(player, vault.attributesApplied);
			addModifiers(player, hotbar);
			vault.attributesApplied = null;
			vault.attributesHotbar = hotbar.copy();
		}
	}

	private static void removeModifiers(LivingEntity entity, ItemStack stack) {
		if (stack.isEmpty()) {
			return;
		}
		stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
			AttributeInstance instance = entity.getAttributes().getInstance(attribute);
			if (instance != null) {
				instance.removeModifier(modifier.id());
			}
		});
	}

	private static void addModifiers(LivingEntity entity, ItemStack stack) {
		if (stack.isEmpty() || stack.isBroken()) {
			return;
		}
		stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
			AttributeInstance instance = entity.getAttributes().getInstance(attribute);
			if (instance != null) {
				instance.removeModifier(modifier.id());
				instance.addTransientModifier(modifier);
			}
		});
	}

	// ------------------------------------------------------------------------------------------
	// Test hooks (package-private, development environment only)
	// ------------------------------------------------------------------------------------------

	static void toggleForTest(ServerPlayer player, boolean active) {
		onToggle(player, active);
	}

	static void selectForTest(ServerPlayer player, int slot) {
		onSelect(player, slot);
	}

	/** Same validation as the network path, without the right-click rate limit. */
	static void effectForTest(ServerPlayer player, int action, float yRot, float xRot) {
		onEffect(player, new ArtificeEffectPayload(action, yRot, xRot), false);
	}
}

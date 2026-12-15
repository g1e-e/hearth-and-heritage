package dev.g1ee.hearthandheritage.heritage;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeServer;
import dev.g1ee.hearthandheritage.network.HeritageChoosePayload;
import dev.g1ee.hearthandheritage.platform.Net;
import dev.g1ee.hearthandheritage.platform.PlayerData;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Server side of heritage assignment: which heritage each player holds, the Operator heritage,
 * the operator's heritage choice, and the basic-pool roll.
 *
 * <ul>
 *   <li>Operator = the player has the gamemaster permission (level 2+, {@link Permissions#COMMANDS_GAMEMASTER}).
 *       /op grants the server's op-permission-level (4 by default), which includes it.</li>
 *   <li>Operators hold {@link Heritages#OPERATOR} (tier Ascended) and can choose any other registered
 *       heritage from the heritage menu. The choice persists (attachment) while they stay an operator.</li>
 *   <li>The Artifice owner always keeps Artifice and its vault; when not an operator their heritage is
 *       Artifice, never a roll.</li>
 *   <li>Losing operator (or first join without a heritage) rolls from {@link Heritages#basicPool()};
 *       with the pool empty the player ends up with no heritage.</li>
 * </ul>
 *
 * <p>Everything that changes a player's heritage is private to this class and server-side. The only
 * public entry points are {@link #init()}, read-only getters, the permission-change refresh (which
 * just re-derives state from the server's own permission data) and development-only test hooks.
 */
public final class HeritageServer {
	/** The player's own heritage id (Operator while an operator). Persistent, survives death. */
	private static final PlayerData.Key<Identifier> HERITAGE = PlayerData.persistent("heritage", Identifier.CODEC, null);

	/** The operator's heritage-menu choice. Persistent, survives death; cleared when they lose operator. */
	private static final PlayerData.Key<Identifier> OPERATOR_CHOICE = PlayerData.persistent("operator_choice", Identifier.CODEC, null);

	/** Fallback operator re-check interval (ticks), for permission changes that bypass /op and /deop. */
	private static final int RECHECK_INTERVAL = 20;

	private static boolean initialized;
	/** Player entities that went through JOIN (or were copied from one on respawn). */
	private static final Set<ServerPlayer> JOINED = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

	private HeritageServer() {
	}

	public static synchronized void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		Net.serverbound(HeritageChoosePayload.TYPE, HeritageChoosePayload.CODEC, (payload, player) -> onChoose(player, payload.heritage().orElse(null)));
		// Registered after ArtificeServer's login listener (same priority: listeners run in registration order).
		NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
			if (event.getEntity() instanceof ServerPlayer player) {
				JOINED.add(player);
				refresh(player, true);
			}
		});
		NeoForge.EVENT_BUS.addListener((PlayerEvent.Clone event) -> {
			if (event.getOriginal() instanceof ServerPlayer oldPlayer && event.getEntity() instanceof ServerPlayer newPlayer) {
				onCopy(oldPlayer, newPlayer, !event.isWasDeath());
			}
		});
		NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
			var server = event.getServer();
			if (server.getTickCount() % RECHECK_INTERVAL == 0) {
				for (ServerPlayer player : server.getPlayerList().getPlayers()) {
					refresh(player, false);
				}
			}
		});
	}

	// --- reads -----------------------------------------------------------------------------------

	/** Whether the player has operator permission right now (live, from the server's permission data). */
	public static boolean isOperator(ServerPlayer player) {
		return !(player instanceof FakePlayer) && player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
	}

	/** The player's own heritage (Operator for operators), or null. */
	public static @Nullable Identifier heritage(ServerPlayer player) {
		return HERITAGE.get(player);
	}

	/** The operator's heritage-menu choice, or null (also null for non-operators). */
	public static @Nullable Identifier operatorChoice(ServerPlayer player) {
		return Heritages.OPERATOR.id().equals(HERITAGE.get(player)) ? OPERATOR_CHOICE.get(player) : null;
	}

	/** The heritage whose abilities the player is using: the operator's choice, or their own heritage. */
	public static @Nullable Identifier activeHeritage(ServerPlayer player) {
		Identifier own = HERITAGE.get(player);
		return Heritages.OPERATOR.id().equals(own) ? OPERATOR_CHOICE.get(player) : own;
	}

	// --- permission changes ----------------------------------------------------------------------

	/**
	 * Re-derives the player's heritage from their current permissions. Called by the PlayerList mixin
	 * whenever vanilla (re)sends a player's permission level (/op, /deop, join), and every second as a
	 * fallback. Idempotent: it only reads authoritative server state.
	 */
	public static void onPermissionsChanged(ServerPlayer player) {
		if (JOINED.contains(player)) {
			refresh(player, false); // before JOIN, the JOIN listener does it
		}
	}

	private static void refresh(ServerPlayer player, boolean joining) {
		if (player instanceof FakePlayer || player.isRemoved() && !joining) {
			return;
		}
		boolean operator = isOperator(player);
		boolean owner = ArtificeServer.isArtificeOwner(player);
		Identifier own = HERITAGE.get(player);
		boolean changed = false;
		if (operator) {
			if (!Heritages.OPERATOR.id().equals(own)) {
				ArtificeServer.deactivate(player);
				OPERATOR_CHOICE.remove(player);
				HERITAGE.set(player, Heritages.OPERATOR.id());
				HearthAndHeritage.LOGGER.info("{} is an operator: heritage set to Operator.", player.getPlainTextName());
				changed = true;
			} else if (OPERATOR_CHOICE.get(player) != null && !Heritages.isChoosableByOperators(OPERATOR_CHOICE.get(player))) {
				ArtificeServer.deactivate(player);
				OPERATOR_CHOICE.remove(player); // a heritage that no longer exists
				changed = true;
			}
		} else if (Heritages.OPERATOR.id().equals(own)) {
			// Lost operator.
			ArtificeServer.deactivate(player);
			OPERATOR_CHOICE.remove(player);
			if (owner) {
				HERITAGE.set(player, Heritages.ARTIFICE.id());
			} else {
				roll(player);
			}
			HearthAndHeritage.LOGGER.info("{} is no longer an operator: heritage is now {}.", player.getPlainTextName(), HERITAGE.get(player));
			changed = true;
		} else if (owner) {
			if (!Heritages.ARTIFICE.id().equals(own)) {
				HERITAGE.set(player, Heritages.ARTIFICE.id());
				changed = true;
			}
		} else if (Heritages.ARTIFICE.id().equals(own)) {
			HearthAndHeritage.LOGGER.warn("Removed Artifice from {}: it is locked to its owner.", player.getPlainTextName());
			ArtificeServer.deactivate(player);
			HERITAGE.remove(player);
			roll(player);
			changed = true;
		} else if (own != null && Heritages.get(own) == null) {
			HERITAGE.remove(player); // a heritage that no longer exists
			roll(player);
			changed = true;
		} else if (own == null && joining) {
			roll(player); // first join (or still no heritage): same roll as losing operator
			changed = true;
		}
		if (changed || joining) {
			ArtificeServer.sync(player);
		}
	}

	/** First-join / de-op roll from the basic pool. With the pool empty the player gets no heritage. */
	private static void roll(ServerPlayer player) {
		Optional<Heritage> rolled = Heritages.rollBasic(player.getRandom());
		if (rolled.isPresent()) {
			HERITAGE.set(player, rolled.get().id());
		} else {
			HERITAGE.remove(player);
		}
	}

	private static void onCopy(ServerPlayer oldPlayer, ServerPlayer newPlayer, boolean alive) {
		// NeoForge copies both attachments (copyOnDeath); re-copy defensively in case of listener order.
		JOINED.add(newPlayer);
		Identifier heritage = HERITAGE.get(oldPlayer);
		if (heritage != null && !HERITAGE.has(newPlayer)) {
			HERITAGE.set(newPlayer, heritage);
		}
		Identifier choice = OPERATOR_CHOICE.get(oldPlayer);
		if (choice != null && !OPERATOR_CHOICE.has(newPlayer)) {
			OPERATOR_CHOICE.set(newPlayer, choice);
		}
	}

	// --- the operator's choice -------------------------------------------------------------------

	private static void onChoose(ServerPlayer player, @Nullable Identifier choice) {
		refresh(player, false);
		if (!isOperator(player) || !Heritages.OPERATOR.id().equals(HERITAGE.get(player))) {
			HearthAndHeritage.LOGGER.warn("Rejected heritage choice {} from non-operator {}", choice, player.getPlainTextName());
			return;
		}
		if (choice != null && !Heritages.isChoosableByOperators(choice)) {
			HearthAndHeritage.LOGGER.warn("Rejected unknown heritage choice {} from {}", choice, player.getPlainTextName());
			return;
		}
		if (Objects.equals(choice, OPERATOR_CHOICE.get(player))) {
			ArtificeServer.sync(player);
			return;
		}
		// Switching away: turn the current heritage's ability off cleanly first (Artifice keeps its vault).
		ArtificeServer.deactivate(player);
		if (choice == null) {
			OPERATOR_CHOICE.remove(player);
		} else {
			OPERATOR_CHOICE.set(player, choice);
		}
		ArtificeServer.sync(player);
	}

	// --- development-only test hooks -------------------------------------------------------------

	private static void requireDevelopment() {
		if (FMLEnvironment.isProduction()) {
			throw new IllegalStateException("Heritage test hooks are only available in a development environment");
		}
	}

	/** Same path as the client's choose packet. */
	public static void chooseForTest(ServerPlayer player, @Nullable Identifier choice) {
		requireDevelopment();
		onChoose(player, choice);
	}

	/** Same path as joining the server. */
	public static void joinForTest(ServerPlayer player) {
		requireDevelopment();
		JOINED.add(player);
		refresh(player, true);
	}
}

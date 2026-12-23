package dev.g1ee.hearthandheritage.heritage;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.network.HeritageSyncPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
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
 * Server side of heritage assignment.
 *
 * <ul>
 *   <li>Operator = the player has the gamemaster permission ({@link Permissions#COMMANDS_GAMEMASTER}).
 *       Operators hold {@link Heritages#OPERATOR} (Ascended) and can pick any other heritage from the
 *       heritage panel. The pick is kept while they stay an operator.</li>
 *   <li>The owner of {@link Kindling} holds it whenever they are not an operator, even if they are
 *       also listed as an Artifice owner.</li>
 *   <li>Artifice owners (listed in the config) hold Artifice whenever they are not operators.</li>
 *   <li>Everyone else rolls from the basic pool on first join and when they lose operator; with the
 *       pool empty they have no heritage.</li>
 * </ul>
 *
 * Everything that changes a heritage is private to this class and runs on the server.
 */
public final class HeritageServer {
	/** The player's own heritage (Operator while an operator). */
	private static final AttachmentType<Identifier> HERITAGE = AttachmentRegistry.create(HearthAndHeritage.id("heritage"),
			builder -> builder.persistent(Identifier.CODEC).copyOnDeath());
	/** The operator's pick in the heritage panel; cleared when they lose operator. */
	private static final AttachmentType<Identifier> OPERATOR_CHOICE = AttachmentRegistry.create(HearthAndHeritage.id("operator_choice"),
			builder -> builder.persistent(Identifier.CODEC).copyOnDeath());

	/** Fallback operator re-check interval in ticks, for permission changes that bypass /op and /deop. */
	private static final int RECHECK_INTERVAL = 20;

	/** Players that went through JOIN (or were copied from one on respawn). */
	private static final Set<ServerPlayer> JOINED = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

	private HeritageServer() {
	}

	public static void init() {
		ModNetworking.onHeritageChoose(HeritageServer::onChoose);
		HeritageCommands.init();
		ServerPlayerEvents.JOIN.register(player -> {
			JOINED.add(player);
			refresh(player, true);
		});
		ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) -> JOINED.add(newPlayer));
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTickCount() % RECHECK_INTERVAL == 0) {
				for (ServerPlayer player : server.getPlayerList().getPlayers()) {
					refresh(player, false);
				}
			}
		});
	}

	// --- reads ------------------------------------------------------------------------------------

	public static boolean isOperator(ServerPlayer player) {
		return !(player instanceof FakePlayer) && player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
	}

	public static boolean isArtificeOwner(ServerPlayer player) {
		return !(player instanceof FakePlayer) && HearthConfig.artificeOwners().contains(player.getUUID());
	}

	/** The unique heritage that belongs to this player while they are not an operator, or null. */
	private static @Nullable Identifier reservedHeritage(ServerPlayer player) {
		if (player instanceof FakePlayer) {
			return null;
		}
		if (Kindling.isOwner(player.getUUID())) {
			return Kindling.ID;
		}
		return isArtificeOwner(player) ? Heritages.ARTIFICE.id() : null;
	}

	/** The player's own heritage (Operator for operators), or null. */
	public static @Nullable Identifier heritage(ServerPlayer player) {
		return player.getAttached(HERITAGE);
	}

	/** The operator's pick in the heritage panel, or null (always null for non-operators). */
	public static @Nullable Identifier operatorChoice(ServerPlayer player) {
		return Heritages.OPERATOR.id().equals(heritage(player)) ? player.getAttached(OPERATOR_CHOICE) : null;
	}

	/** The heritage whose abilities the player uses: the operator's pick, or their own heritage. */
	public static @Nullable Heritage activeHeritage(ServerPlayer player) {
		Identifier own = heritage(player);
		return Heritages.get(Heritages.OPERATOR.id().equals(own) ? player.getAttached(OPERATOR_CHOICE) : own);
	}

	public static @Nullable HeritageTier tier(ServerPlayer player) {
		// Tiers are not tracked per player yet: only Operator has a known tier.
		return Heritages.OPERATOR.id().equals(heritage(player)) ? Heritages.OPERATOR_TIER : null;
	}

	// --- permission changes -----------------------------------------------------------------------

	/** Called whenever vanilla (re)sends a player's permission level (/op, /deop, join). */
	public static void onPermissionsChanged(ServerPlayer player) {
		if (JOINED.contains(player)) {
			refresh(player, false); // before JOIN, the JOIN listener does it
		}
	}

	/** Re-derives the player's heritage from permissions and the config. Idempotent. */
	public static void refresh(ServerPlayer player, boolean joining) {
		if (player instanceof FakePlayer || player.isRemoved() && !joining) {
			return;
		}
		Heritage before = activeHeritage(player);
		boolean operator = isOperator(player);
		Identifier reserved = reservedHeritage(player);
		Identifier own = heritage(player);
		boolean changed = false;
		if (operator) {
			if (!Heritages.OPERATOR.id().equals(own)) {
				player.removeAttached(OPERATOR_CHOICE);
				player.setAttached(HERITAGE, Heritages.OPERATOR.id());
				HearthAndHeritage.LOGGER.info("{} is an operator: heritage set to Operator.", player.getPlainTextName());
				changed = true;
			} else if (player.getAttached(OPERATOR_CHOICE) != null && !Heritages.isChoosableBy(player.getUUID(), player.getAttached(OPERATOR_CHOICE))) {
				player.removeAttached(OPERATOR_CHOICE); // no longer exists, or not theirs to pick
				changed = true;
			}
		} else if (Heritages.OPERATOR.id().equals(own)) {
			player.removeAttached(OPERATOR_CHOICE);
			if (reserved != null) {
				player.setAttached(HERITAGE, reserved);
			} else {
				roll(player);
			}
			HearthAndHeritage.LOGGER.info("{} is no longer an operator: heritage is now {}.", player.getPlainTextName(), heritage(player));
			changed = true;
		} else if (reserved != null) {
			if (!reserved.equals(own)) {
				player.setAttached(HERITAGE, reserved);
				changed = true;
			}
		} else if (Heritages.ARTIFICE.id().equals(own) || Kindling.ID.equals(own)) {
			HearthAndHeritage.LOGGER.info("Removed {} from {}: they are not its owner.", own, player.getPlainTextName());
			player.removeAttached(HERITAGE);
			roll(player);
			changed = true;
		} else if (own != null && Heritages.get(own) == null) {
			player.removeAttached(HERITAGE); // a heritage that no longer exists
			roll(player);
			changed = true;
		} else if (own == null && joining) {
			roll(player);
			changed = true;
		}
		if (changed) {
			afterChange(player, before);
		} else if (joining) {
			sync(player);
		}
	}

	private static void roll(ServerPlayer player) {
		Optional<Heritage> rolled = Heritages.rollBasic(player.getRandom());
		if (rolled.isPresent()) {
			player.setAttached(HERITAGE, rolled.get().id());
		} else {
			player.removeAttached(HERITAGE);
		}
	}

	private static void afterChange(ServerPlayer player, @Nullable Heritage before) {
		if (!Objects.equals(before, activeHeritage(player))) {
			AbilityServer.onHeritageChanged(player);
		}
		sync(player);
	}

	// --- the operator's pick ----------------------------------------------------------------------

	private static void onChoose(ServerPlayer player, @Nullable Identifier choice) {
		refresh(player, false);
		if (!isOperator(player) || !Heritages.OPERATOR.id().equals(heritage(player))) {
			HearthAndHeritage.LOGGER.warn("Rejected heritage choice {} from non-operator {}", choice, player.getPlainTextName());
			return;
		}
		if (choice != null && !Heritages.isChoosableBy(player.getUUID(), choice)) {
			HearthAndHeritage.LOGGER.warn("Rejected heritage choice {} from {}", choice, player.getPlainTextName());
			return;
		}
		if (Objects.equals(choice, player.getAttached(OPERATOR_CHOICE))) {
			sync(player);
			return;
		}
		Heritage before = activeHeritage(player);
		if (choice == null) {
			player.removeAttached(OPERATOR_CHOICE);
		} else {
			player.setAttached(OPERATOR_CHOICE, choice);
		}
		afterChange(player, before);
	}

	// --- sync -------------------------------------------------------------------------------------

	public static void sync(ServerPlayer player) {
		HeritageTier tier = tier(player);
		ModNetworking.send(player, new HeritageSyncPayload(
				Optional.ofNullable(heritage(player)),
				Optional.ofNullable(tier).map(HeritageTier::number),
				Optional.ofNullable(operatorChoice(player))));
	}

	// --- development-only test hooks --------------------------------------------------------------

	private static void requireDevelopment() {
		if (!FabricLoader.getInstance().isDevelopmentEnvironment()) {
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

	/** Gives the player a heritage directly, bypassing the rules (until the next refresh changes it). */
	public static void setHeritageForTest(ServerPlayer player, @Nullable Identifier heritage) {
		requireDevelopment();
		Heritage before = activeHeritage(player);
		if (heritage == null) {
			player.removeAttached(HERITAGE);
		} else {
			player.setAttached(HERITAGE, heritage);
		}
		afterChange(player, before);
	}
}

package dev.g1ee.hearthandheritage.heritage;

import com.mojang.serialization.Codec;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.AbilityServer;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import dev.g1ee.hearthandheritage.network.HeritageSyncPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;

/**
 * Server side of heritage assignment.
 *
 * <ul>
 *   <li>The owner of {@link Kindling} holds it, unless an admin switched them to something else.</li>
 *   <li>Everyone else rolls from the basic pool on first join; with the pool empty they have no heritage.</li>
 * </ul>
 *
 * Everything that changes a heritage is private to this class and runs on the server.
 */
public final class HeritageServer {
	private static final AttachmentType<Identifier> HERITAGE = AttachmentRegistry.create(HearthAndHeritage.id("heritage"),
			builder -> builder.persistent(Identifier.CODEC).copyOnDeath());
	/** Set on Kindling's owner while an admin has them on another heritage, so that joining keeps it. */
	private static final AttachmentType<Boolean> SWITCHED_AWAY = AttachmentRegistry.create(HearthAndHeritage.id("switched_away"),
			builder -> builder.persistent(Codec.BOOL).copyOnDeath());

	private HeritageServer() {
	}

	public static void init() {
		HeritageCommands.init();
		ServerPlayerEvents.JOIN.register(HeritageServer::onJoin);
	}

	// --- reads ------------------------------------------------------------------------------------

	/** The id of the player's heritage, or null. */
	public static @Nullable Identifier heritage(ServerPlayer player) {
		return player.getAttached(HERITAGE);
	}

	/** The heritage whose abilities the player uses, or null. */
	public static @Nullable Heritage activeHeritage(ServerPlayer player) {
		return Heritages.get(heritage(player));
	}

	// --- assignment -------------------------------------------------------------------------------

	/** Gives a joining player the heritage they should have, keeping the one they already hold if it is still valid. */
	private static void onJoin(ServerPlayer player) {
		Heritage before = activeHeritage(player);
		if (Kindling.isOwner(player.getUUID())) {
			if (before == null || !player.hasAttached(SWITCHED_AWAY)) {
				player.removeAttached(SWITCHED_AWAY);
				player.setAttached(HERITAGE, Kindling.ID);
			}
		} else if (before == null || before == Kindling.HERITAGE) {
			roll(player); // new here, holding a heritage that no longer exists, or not Kindling's owner
		}
		afterChange(player, before);
	}

	private static void roll(ServerPlayer player) {
		Optional<Heritage> rolled = Heritages.rollBasic(player.getRandom());
		if (rolled.isPresent()) {
			player.setAttached(HERITAGE, rolled.get().id());
		} else {
			player.removeAttached(HERITAGE);
		}
	}

	/** Whether the player may hold the heritage at all: Kindling is only its owner's. */
	static boolean canHold(ServerPlayer player, Heritage heritage) {
		return heritage != Kindling.HERITAGE || Kindling.isOwner(player.getUUID());
	}

	/** Gives the player a heritage they {@linkplain #canHold can hold}, for good. For the admin command. */
	static void switchTo(ServerPlayer player, Heritage heritage) {
		Heritage before = activeHeritage(player);
		player.setAttached(HERITAGE, heritage.id());
		if (Kindling.isOwner(player.getUUID()) && heritage != Kindling.HERITAGE) {
			player.setAttached(SWITCHED_AWAY, true);
		} else {
			player.removeAttached(SWITCHED_AWAY);
		}
		afterChange(player, before);
	}

	private static void afterChange(ServerPlayer player, @Nullable Heritage before) {
		if (!Objects.equals(before, activeHeritage(player))) {
			AbilityServer.onHeritageChanged(player);
		}
		sync(player);
	}

	// --- sync -------------------------------------------------------------------------------------

	public static void sync(ServerPlayer player) {
		ModNetworking.send(player, new HeritageSyncPayload(Optional.ofNullable(heritage(player))));
	}

	// --- development-only test hooks --------------------------------------------------------------

	/** Same path as joining the server. */
	public static void joinForTest(ServerPlayer player) {
		HearthAndHeritage.requireDevelopment();
		onJoin(player);
	}

	/** Gives the player a heritage directly, bypassing the rules (until they join again). */
	public static void setHeritageForTest(ServerPlayer player, @Nullable Identifier heritage) {
		HearthAndHeritage.requireDevelopment();
		Heritage before = activeHeritage(player);
		if (heritage == null) {
			player.removeAttached(HERITAGE);
		} else {
			player.setAttached(HERITAGE, heritage);
		}
		afterChange(player, before);
	}
}

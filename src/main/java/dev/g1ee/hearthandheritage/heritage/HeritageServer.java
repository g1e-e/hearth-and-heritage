package dev.g1ee.hearthandheritage.heritage;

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
 *   <li>The owner of {@link Kindling} always holds it.</li>
 *   <li>Everyone else rolls from the basic pool on first join; with the pool empty they have no heritage.</li>
 * </ul>
 *
 * Everything that changes a heritage is private to this class and runs on the server.
 */
public final class HeritageServer {
	private static final AttachmentType<Identifier> HERITAGE = AttachmentRegistry.create(HearthAndHeritage.id("heritage"),
			builder -> builder.persistent(Identifier.CODEC).copyOnDeath());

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
			player.setAttached(HERITAGE, Kindling.ID);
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

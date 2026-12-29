package dev.g1ee.hearthandheritage.heritage;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Every heritage that exists. {@link Kindling} is unique. Everyone else rolls from the basic
 * pool, which heritages join with {@link #registerBasic}.
 */
public final class Heritages {
	private static final Map<Identifier, Heritage> BY_ID = new LinkedHashMap<>();
	private static final List<Heritage> BASIC_POOL = new ArrayList<>();

	/** What the client knows about its own player; set by the client mod. */
	private static Function<Player, @Nullable Heritage> clientView = player -> null;

	private Heritages() {
	}

	/** Registers a heritage that is never rolled (unique or special heritages). */
	public static Heritage register(Heritage heritage) {
		if (BY_ID.putIfAbsent(heritage.id(), heritage) != null) {
			throw new IllegalStateException("Duplicate heritage " + heritage.id());
		}
		return heritage;
	}

	/** Registers a heritage and adds it to the basic pool that players roll from. */
	public static Heritage registerBasic(Heritage heritage) {
		register(heritage);
		BASIC_POOL.add(heritage);
		return heritage;
	}

	public static @Nullable Heritage get(@Nullable Identifier id) {
		return id == null ? null : BY_ID.get(id);
	}

	/** The player's heritage right now, or null. On the client this is known only for its own player. */
	public static @Nullable Heritage active(Player player) {
		return player instanceof ServerPlayer serverPlayer ? HeritageServer.activeHeritage(serverPlayer) : clientView.apply(player);
	}

	public static void setClientView(Function<Player, @Nullable Heritage> view) {
		clientView = view;
	}

	/** Every heritage, in the order they were registered. */
	public static Collection<Heritage> all() {
		return Collections.unmodifiableCollection(BY_ID.values());
	}

	public static List<Heritage> basicPool() {
		return List.copyOf(BASIC_POOL);
	}

	/** A random basic heritage, or empty while the pool is empty. */
	public static Optional<Heritage> rollBasic(RandomSource random) {
		if (BASIC_POOL.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(BASIC_POOL.get(random.nextInt(BASIC_POOL.size())));
	}
}

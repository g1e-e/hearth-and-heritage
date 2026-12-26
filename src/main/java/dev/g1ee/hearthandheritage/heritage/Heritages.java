package dev.g1ee.hearthandheritage.heritage;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.kindling.Kindling;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Every heritage that exists. {@link Kindling} is unique and registers itself. The basic pool, which
 * players roll from, is empty until basic heritages are added with {@link #registerBasic}.
 */
public final class Heritages {
	private static final Map<Identifier, Heritage> BY_ID = new LinkedHashMap<>();
	private static final List<Heritage> BASIC_POOL = new ArrayList<>();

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

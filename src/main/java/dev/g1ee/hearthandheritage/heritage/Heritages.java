package dev.g1ee.hearthandheritage.heritage;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The heritages that exist: Artifice (unique) and Operator (every server operator). The basic
 * heritage pool, which first-join and de-op rolls draw from, is empty until basic heritages are added.
 */
public final class Heritages {
	private static final Map<Identifier, Heritage> BY_ID = new LinkedHashMap<>();
	/** Basic heritages a player can be rolled into. No basic heritages exist yet, so it is empty. */
	private static final List<Heritage> BASIC_POOL = new ArrayList<>();

	/** Unique heritage, locked to a single Minecraft account. See {@code ArtificeOwnership}. */
	public static final Heritage ARTIFICE = register(new Heritage(HearthAndHeritage.id("artifice"), true));
	/** Held by every player with operator permissions. Its tier is always Ascended. */
	public static final Heritage OPERATOR = register(new Heritage(HearthAndHeritage.id("operator"), false));
	/** Operator's tier. */
	public static final HeritageTier OPERATOR_TIER = HeritageTier.ASCENDED;

	private Heritages() {
	}

	private static Heritage register(Heritage heritage) {
		if (BY_ID.putIfAbsent(heritage.id(), heritage) != null) {
			throw new IllegalStateException("Duplicate heritage " + heritage.id());
		}
		return heritage;
	}

	/** Registers a heritage and adds it to the basic pool. For future basic heritages. */
	@SuppressWarnings("unused")
	private static Heritage registerBasic(Heritage heritage) {
		register(heritage);
		BASIC_POOL.add(heritage);
		return heritage;
	}

	public static @Nullable Heritage get(@Nullable Identifier id) {
		return id == null ? null : BY_ID.get(id);
	}

	/** Every registered heritage, in registration order. */
	public static List<Heritage> all() {
		return List.copyOf(BY_ID.values());
	}

	/** What an operator can pick from the heritage menu: every registered heritage except Operator itself. */
	public static List<Heritage> choosableByOperators() {
		List<Heritage> list = new ArrayList<>();
		for (Heritage heritage : BY_ID.values()) {
			if (heritage != OPERATOR) {
				list.add(heritage);
			}
		}
		return Collections.unmodifiableList(list);
	}

	public static boolean isChoosableByOperators(@Nullable Identifier id) {
		Heritage heritage = get(id);
		return heritage != null && heritage != OPERATOR;
	}

	public static List<Heritage> basicPool() {
		return Collections.unmodifiableList(BASIC_POOL);
	}

	/** A random basic heritage (the first-join roll), or empty while the pool is empty. */
	public static Optional<Heritage> rollBasic(RandomSource random) {
		if (BASIC_POOL.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(BASIC_POOL.get(random.nextInt(BASIC_POOL.size())));
	}
}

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
import java.util.UUID;

/**
 * Every heritage that exists. Artifice is unique (see {@link HeritageServer#isArtificeOwner}), so is
 * {@link Kindling} (which registers itself), and
 * Operator is held by every server operator. The basic pool, which first-join and de-op rolls draw
 * from, is empty until basic heritages are added with {@link #registerBasic}.
 */
public final class Heritages {
	private static final Map<Identifier, Heritage> BY_ID = new LinkedHashMap<>();
	private static final List<Heritage> BASIC_POOL = new ArrayList<>();

	/** Unique heritage, held only by the players listed in the config. No abilities yet. */
	public static final Heritage ARTIFICE = register(new Heritage(HearthAndHeritage.id("artifice"), true, Optional.empty()));
	/** Held by every player with operator permissions. Its tier is always Ascended. */
	public static final Heritage OPERATOR = register(new Heritage(HearthAndHeritage.id("operator"), false, Optional.empty()));
	public static final HeritageTier OPERATOR_TIER = HeritageTier.ASCENDED;

	private Heritages() {
	}

	/** Registers a heritage that is never rolled (unique or special heritages). */
	public static Heritage register(Heritage heritage) {
		if (BY_ID.putIfAbsent(heritage.id(), heritage) != null) {
			throw new IllegalStateException("Duplicate heritage " + heritage.id());
		}
		return heritage;
	}

	/** Registers a heritage and adds it to the basic pool that first-join and de-op rolls draw from. */
	public static Heritage registerBasic(Heritage heritage) {
		register(heritage);
		BASIC_POOL.add(heritage);
		return heritage;
	}

	public static @Nullable Heritage get(@Nullable Identifier id) {
		return id == null ? null : BY_ID.get(id);
	}

	public static List<Heritage> all() {
		return List.copyOf(BY_ID.values());
	}

	/**
	 * What this operator can pick from the heritage panel: every heritage except Operator itself, and
	 * Kindling only if it is theirs.
	 */
	public static List<Heritage> choosableBy(UUID operator) {
		return BY_ID.values().stream().filter(heritage -> isChoosableBy(operator, heritage.id())).toList();
	}

	public static boolean isChoosableBy(UUID operator, @Nullable Identifier id) {
		Heritage heritage = get(id);
		return heritage != null && heritage != OPERATOR && (!Kindling.ID.equals(heritage.id()) || Kindling.isOwner(operator));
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

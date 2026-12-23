package dev.g1ee.hearthandheritage.kindling;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * How far a player has attuned to each artifact, saved with the player and kept through death.
 *
 * @param progress ticks of real use, per artifact
 * @param attuned  the artifact they are attuned to; having one is what makes them The Hearth
 */
public record Attunement(Map<Identifier, Integer> progress, Optional<Identifier> attuned) {
	public static final Attunement NONE = new Attunement(Map.of(), Optional.empty());
	public static final Codec<Attunement> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.unboundedMap(Identifier.CODEC, Codec.INT).optionalFieldOf("progress", Map.of()).forGetter(Attunement::progress),
			Identifier.CODEC.optionalFieldOf("attuned").forGetter(Attunement::attuned)
	).apply(instance, Attunement::new));

	public Attunement {
		progress = Map.copyOf(progress);
	}

	public int progressOf(Identifier artifact) {
		return progress.getOrDefault(artifact, 0);
	}

	Attunement withProgress(Identifier artifact, int ticks) {
		Map<Identifier, Integer> changed = new HashMap<>(progress);
		changed.put(artifact, ticks);
		return new Attunement(changed, attuned);
	}

	Attunement attunedTo(Identifier artifact) {
		return new Attunement(progress, Optional.of(artifact));
	}

	/** Loses the attunement and that artifact's progress; progress on every other artifact stays. */
	Attunement reverted() {
		Map<Identifier, Integer> changed = new HashMap<>(progress);
		attuned.ifPresent(changed::remove);
		return new Attunement(changed, Optional.empty());
	}
}

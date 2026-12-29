package dev.g1ee.hearthandheritage.ability;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.g1ee.hearthandheritage.ability.input.InputBinding;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * A player's ability state on the server. Cooldowns and stacks are saved with the player (as game
 * times, so they keep running while offline); the awakening, a held ability and any held click are not saved, so a
 * relog always starts outside the awakening.
 */
public final class AbilityState {
	public static final Codec<AbilityState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.unboundedMap(Identifier.CODEC, Codec.LONG).optionalFieldOf("cooldowns", Map.of()).forGetter(s -> s.cooldownUntil),
			Codec.unboundedMap(Identifier.CODEC, Stacks.CODEC).optionalFieldOf("stacks", Map.of()).forGetter(s -> s.stacks)
	).apply(instance, AbilityState::new));

	/** Ability or skill id to the game time its cooldown ends. */
	final Map<Identifier, Long> cooldownUntil;
	/** Stacking ability id to its stacks. */
	final Map<Identifier, Stacks> stacks;

	@Nullable AwakeningAbility awakening;
	long awakenedAt;
	int selected;
	@Nullable HeldInput held;

	/** The held ability that is running. */
	@Nullable HeldAbility holding;
	int holdingTicks;
	/** The button was let go, and it only runs on until its shortest time is over. */
	boolean holdReleased;

	public AbilityState() {
		this(Map.of(), Map.of());
	}

	private AbilityState(Map<Identifier, Long> cooldownUntil, Map<Identifier, Stacks> stacks) {
		this.cooldownUntil = new HashMap<>(cooldownUntil);
		this.stacks = new HashMap<>(stacks);
	}

	long cooldownLeft(Identifier id, long now) {
		Long until = cooldownUntil.get(id);
		return until == null ? 0 : Math.max(0, until - now);
	}

	void startCooldown(Identifier id, int ticks, long now) {
		if (ticks > 0) {
			cooldownUntil.put(id, now + ticks);
		} else {
			cooldownUntil.remove(id);
		}
	}

	/** Drops finished cooldowns so the saved map does not grow. */
	void pruneCooldowns(long now) {
		cooldownUntil.values().removeIf(until -> until <= now);
	}

	int stacksOf(Identifier id) {
		Stacks value = stacks.get(id);
		return value == null ? 0 : value.count();
	}

	/** Stack count and the game time the current stack timer runs out. */
	record Stacks(int count, long expiresAt) {
		static final Codec<Stacks> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.INT.fieldOf("count").forGetter(Stacks::count),
				Codec.LONG.fieldOf("expires_at").forGetter(Stacks::expiresAt)
		).apply(instance, Stacks::new));
	}

	/** A click being held for a hold or charge binding. */
	static final class HeldInput {
		final int slot;
		final AwakeningSkill skill;
		final InputBinding binding;
		final long pressedAt;
		int fired;

		HeldInput(int slot, AwakeningSkill skill, InputBinding binding, long pressedAt) {
			this.slot = slot;
			this.skill = skill;
			this.binding = binding;
			this.pressedAt = pressedAt;
		}
	}
}

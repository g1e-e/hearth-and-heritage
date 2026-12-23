package dev.g1ee.hearthandheritage.ability;

import dev.g1ee.hearthandheritage.ability.input.InputBinding;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/**
 * One slot of an awakening's vertical hotbar: a name, an icon, a cooldown and the input bindings that
 * fire it while it is selected. A click only stops doing its vanilla thing when one of these
 * bindings matches it.
 *
 * @param id            unique id, used for its cooldown and translation key {@code skill.<namespace>.<path>}
 * @param icon          what the hotbar slot shows
 * @param cooldownTicks ticks after firing before this skill can fire again (holds start it on release)
 */
public record AwakeningSkill(Identifier id, Supplier<ItemStack> icon, int cooldownTicks, List<InputBinding> bindings) {
	public AwakeningSkill {
		bindings = List.copyOf(bindings);
		if (bindings.isEmpty()) {
			throw new IllegalArgumentException("Skill " + id + " has no bindings");
		}
	}

	/** The id this binding's cooldown runs under: its own if it has one, otherwise the whole skill's. */
	public Identifier cooldownId(InputBinding binding) {
		return binding.cooldown().map(InputBinding.Cooldown::id).orElse(id);
	}

	public int cooldownTicks(InputBinding binding) {
		return binding.cooldown().map(InputBinding.Cooldown::ticks).orElse(cooldownTicks);
	}

	/** The longest cooldown running on this skill, its bindings' own included. */
	public long longestCooldown(ToLongFunction<Identifier> cooldownLeft) {
		long longest = cooldownLeft.applyAsLong(id);
		for (InputBinding binding : bindings) {
			longest = Math.max(longest, cooldownLeft.applyAsLong(cooldownId(binding)));
		}
		return longest;
	}

	public Component displayName() {
		return Component.translatable(id.toLanguageKey("skill"));
	}
}

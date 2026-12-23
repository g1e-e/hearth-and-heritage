package dev.g1ee.hearthandheritage.kindling;

import dev.g1ee.hearthandheritage.ability.AwakeningSkill;
import dev.g1ee.hearthandheritage.ability.input.InputBinding;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * An item a Kindling can equip to use its power. The whole artifact is one slot of the side hotbar;
 * its abilities are the bindings of that slot. Register with {@link Artifacts#register}.
 *
 * @param item             the item that is this artifact
 * @param skill            the hotbar slot: the artifact's icon and all of its abilities
 * @param passives         effects that need no click, see {@link ArtifactPassive}
 * @param attunementFactor how long attuning takes compared to the configured time (2 = twice as long)
 */
public record Artifact(Identifier id, Item item, AwakeningSkill skill, List<ArtifactPassive> passives, double attunementFactor) {
	public Artifact {
		passives = List.copyOf(passives);
		if (!(attunementFactor > 0.0)) {
			throw new IllegalArgumentException("Artifact " + id + " has a bad attunement factor " + attunementFactor);
		}
	}

	/** Give each binding its own cooldown with {@link InputBinding.Builder#cooldown}. */
	public static Artifact of(Identifier id, Item item, List<InputBinding> abilities, List<ArtifactPassive> passives, double attunementFactor) {
		return new Artifact(id, item, new AwakeningSkill(id, () -> new ItemStack(item), 0, abilities), passives, attunementFactor);
	}
}

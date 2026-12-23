package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.input.InputBinding;
import dev.g1ee.hearthandheritage.ability.input.InputButton;
import dev.g1ee.hearthandheritage.kindling.Artifact;
import dev.g1ee.hearthandheritage.kindling.Artifacts;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;

import java.util.List;

/**
 * The World Heart, the most powerful artifact. It is made from a dragon egg, see
 * {@link WorldHeartRitual}. Its power is reshaping the terrain: holding attack grabs the ground, see {@link Grab}.
 */
public final class WorldHeart {
	public static final Identifier ID = HearthAndHeritage.id("world_heart");
	private static final ResourceKey<Item> KEY = ResourceKey.create(Registries.ITEM, ID);
	public static final Item ITEM = Registry.register(BuiltInRegistries.ITEM, KEY,
			new Item(new Item.Properties().setId(KEY).stacksTo(1).rarity(Rarity.EPIC).fireResistant()));
	public static final Artifact ARTIFACT = Artifacts.register(Artifact.of(ID, ITEM, List.of(
			InputBinding.on(InputButton.ATTACK).channel(GrabServer.ACTION)), List.of(), 1.0));

	private WorldHeart() {
	}

	/** Loads the class, which registers the item and the artifact. */
	public static void init() {
		GrabServer.init();
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.INGREDIENTS).register(output -> output.accept(ITEM));
	}
}

package dev.g1ee.hhtest.dummymod;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.component.UseCooldown;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * A stand-in for an unrelated content mod (its own package, nothing Artifice-specific): custom
 * items, a custom projectile, and Fabric event listeners. Only the gametest source set has it.
 */
public final class DummyMod implements ModInitializer {
	public static final String NS = "hh_dummy";

	public static Item CHARGE_STAFF;
	public static Item TETHER_ROD;
	public static Item TICK_WAND;
	public static Item RATION;
	public static Item PLAIN;
	public static EntityType<DummyBolt> BOLT;
	public static Item PEBBLE;
	public static Item TONIC;
	public static EntityType<PebbleProjectile> PEBBLE_ENTITY;

	/** Players whose Fabric event listener activity is recorded / who get a listener disarm attempt. */
	public static final Set<UUID> WATCHED = ConcurrentHashMap.newKeySet();
	public static final Set<UUID> GREEDY_LISTENER = ConcurrentHashMap.newKeySet();
	public static final List<ItemStack> USE_EVENT_SAW = Collections.synchronizedList(new ArrayList<>());
	public static final List<ItemStack> ATTACK_EVENT_SAW = Collections.synchronizedList(new ArrayList<>());

	private static Item item(String name, Function<Item.Properties, Item> factory, Item.Properties properties) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(NS, name));
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(properties.setId(key)));
	}

	@Override
	public void onInitialize() {
		CHARGE_STAFF = item("charge_staff", ChargeStaffItem::new, new Item.Properties().durability(50));
		TETHER_ROD = item("tether_rod", TetherRodItem::new, new Item.Properties().durability(50));
		TICK_WAND = item("tick_wand", TickWandItem::new, new Item.Properties());
		RATION = item("ration", Item::new, new Item.Properties().stacksTo(16)
				.component(DataComponents.CONSUMABLE, Consumable.builder().consumeSeconds(1.0F).build())
				.component(DataComponents.USE_COOLDOWN, new UseCooldown(2.0F)));
		PLAIN = item("plain", Item::new, new Item.Properties());
		PEBBLE = item("pebble", PebbleItem::new, new Item.Properties().stacksTo(16));
		TONIC = item("tonic", TonicItem::new, new Item.Properties().stacksTo(8)
				.component(DataComponents.CONSUMABLE, Consumable.builder().consumeSeconds(0.5F).build()));
		ResourceKey<EntityType<?>> pebbleKey = ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(NS, "pebble"));
		PEBBLE_ENTITY = Registry.register(BuiltInRegistries.ENTITY_TYPE, pebbleKey,
				EntityType.Builder.<PebbleProjectile>of(PebbleProjectile::new, MobCategory.MISC).sized(0.25F, 0.25F).build(pebbleKey));
		ResourceKey<EntityType<?>> boltKey = ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(NS, "bolt"));
		BOLT = Registry.register(BuiltInRegistries.ENTITY_TYPE, boltKey,
				EntityType.Builder.<DummyBolt>of(DummyBolt::new, MobCategory.MISC).sized(0.25F, 0.25F).noSave().build(boltKey));

		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (WATCHED.contains(player.getUUID())) {
				USE_EVENT_SAW.add(player.getItemInHand(hand).copy());
			}
			if (GREEDY_LISTENER.contains(player.getUUID())) {
				steal(player, hand);
			}
			return InteractionResult.PASS;
		});
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (WATCHED.contains(player.getUUID())) {
				ATTACK_EVENT_SAW.add(player.getMainHandItem().copy());
			}
			if (GREEDY_LISTENER.contains(player.getUUID())) {
				steal(player, InteractionHand.MAIN_HAND);
			}
			return InteractionResult.PASS;
		});
	}

	/** What a careless/hostile mod might do with the hand it reads: drop it and clear the hand. */
	public static void steal(Player player, InteractionHand hand) {
		ItemStack held = player.getItemInHand(hand);
		player.setItemInHand(hand, ItemStack.EMPTY);
		player.drop(held, false);
		player.getInventory().add(held.copy());
		held.setCount(0);
	}
}

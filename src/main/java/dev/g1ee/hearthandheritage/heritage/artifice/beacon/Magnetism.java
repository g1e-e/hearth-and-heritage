package dev.g1ee.hearthandheritage.heritage.artifice.beacon;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Which items (and placed blocks) are magnetic for the beacon.
 * <ul>
 *   <li>Base: for every material {@code <name>} with both a {@code c:raw_materials/<name>} and a
 *       {@code c:ingots/<name>} convention tag, every item in either tag (raw iron and iron ingots,
 *       raw copper and copper ingots, raw gold and gold ingots, and modded metals the same way).</li>
 *   <li>Closure: anything a recipe of any type produces, when one of its ingredient slots REQUIRES a
 *       magnetic item (every item the slot accepts is magnetic, so "any wool" or "any trim material"
 *       slots do not count, and recipes that merely modify an item they accept as an input, such as
 *       armor trims or dyeing, are not counted), repeated until nothing changes (ingot, nugget, lantern, ...). Ingredients and results are
 *       read generically ({@link Recipe#placementInfo()} and {@link Recipe#display()}), so modded recipe
 *       types that expose them count too; special recipes without readable ingredients do not.</li>
 *   <li>A block is magnetic when its item form is.</li>
 * </ul>
 * Computed on the server from the live recipes and tags at server start and after every datapack
 * reload, and cached. Only the server uses it (the client never needs the set), so it is not synced.
 */
public final class Magnetism {
	private static volatile Set<Item> magnetic = Set.of();

	private Magnetism() {
	}

	public static boolean isMagnetic(@Nullable Item item) {
		return item != null && item != Items.AIR && magnetic.contains(item);
	}

	public static boolean isMagnetic(@Nullable ItemStack stack) {
		return stack != null && !stack.isEmpty() && isMagnetic(stack.getItem());
	}

	public static boolean isMagnetic(@Nullable BlockState state) {
		return state != null && !state.isAir() && isMagnetic(state.getBlock().asItem());
	}

	/** The current magnetic item set (unmodifiable). */
	public static Set<Item> magneticItems() {
		return magnetic;
	}

	/** Recomputes the set from the server's live tags and recipes. */
	public static void recompute(MinecraftServer server) {
		long start = System.nanoTime();
		Registry<Item> items = server.registryAccess().lookupOrThrow(Registries.ITEM);
		Set<Item> result = Collections.newSetFromMap(new IdentityHashMap<>());

		// Base: materials with both a raw_materials and an ingots convention tag.
		items.getTags().forEach(named -> {
			Identifier id = named.key().location();
			if (!"c".equals(id.getNamespace()) || !id.getPath().startsWith("raw_materials/")) {
				return;
			}
			String material = id.getPath().substring("raw_materials/".length());
			if (material.isEmpty()) {
				return;
			}
			TagKey<Item> ingots = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "ingots/" + material));
			List<Item> ingotItems = new ArrayList<>();
			items.getTagOrEmpty(ingots).forEach(holder -> ingotItems.add(holder.value()));
			List<Item> rawItems = new ArrayList<>();
			for (Holder<Item> holder : (HolderSet<Item>) named) {
				rawItems.add(holder.value());
			}
			if (!ingotItems.isEmpty() && !rawItems.isEmpty()) {
				result.addAll(ingotItems);
				result.addAll(rawItems);
			}
		});
		// Dyes are never magnetic and never spread it (c:dyes and its subtags, vanilla #dyes, any *_dye item).
		Set<Item> dyes = Collections.newSetFromMap(new IdentityHashMap<>());
		items.getTags().forEach(named -> {
			Identifier id = named.key().location();
			boolean dyeTag = ("c".equals(id.getNamespace()) && (id.getPath().equals("dyes") || id.getPath().startsWith("dyes/")))
					|| ("minecraft".equals(id.getNamespace()) && id.getPath().equals("dyes"));
			if (dyeTag) {
				for (Holder<Item> holder : (HolderSet<Item>) named) {
					dyes.add(holder.value());
				}
			}
		});
		items.entrySet().forEach(entry -> {
			if (entry.getKey().identifier().getPath().endsWith("_dye")) {
				dyes.add(entry.getValue());
			}
		});
		result.removeAll(dyes);
		result.remove(Items.AIR);
		int base = result.size();

		// Recipe edges: ingredient alternatives -> results.
		ContextMap context = SlotDisplayContext.fromLevel(server.overworld());
		List<Edge> edges = new ArrayList<>();
		for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
			try {
				Edge edge = edge(holder.value(), context);
				if (edge != null) {
					edges.add(edge);
				}
			} catch (RuntimeException e) {
				HearthAndHeritage.LOGGER.debug("Beacon: skipped unreadable recipe {}", holder.id(), e);
			}
		}

		// Fixed point.
		boolean changed = true;
		while (changed) {
			changed = false;
			for (Edge edge : edges) {
				if (!edge.done && edge.usesAny(result)) {
					edge.done = true;
					for (Item out : edge.results) {
						if (out != Items.AIR && !dyes.contains(out) && result.add(out)) {
							changed = true;
						}
					}
				}
			}
		}
		magnetic = Collections.unmodifiableSet(result);
		HearthAndHeritage.LOGGER.info("Beacon: {} magnetic items ({} from convention tags, {} recipes read) in {} ms",
				result.size(), base, edges.size(), (System.nanoTime() - start) / 1_000_000);
	}

	@SuppressWarnings("deprecation") // Ingredient.items(): the only generic way to list every alternative
	private static @Nullable Edge edge(Recipe<?> recipe, ContextMap context) {
		PlacementInfo placement = recipe.placementInfo();
		if (placement.isImpossibleToPlace()) {
			return null;
		}
		List<Set<Item>> ingredients = new ArrayList<>();
		for (Ingredient ingredient : placement.ingredients()) {
			Set<Item> alternatives = Collections.newSetFromMap(new IdentityHashMap<>());
			ingredient.items().forEach(h -> alternatives.add(h.value()));
			if (!alternatives.isEmpty()) {
				ingredients.add(alternatives);
			}
		}
		if (ingredients.isEmpty()) {
			return null;
		}
		Set<Item> results = Collections.newSetFromMap(new IdentityHashMap<>());
		for (RecipeDisplay display : recipe.display()) {
			for (ItemStack stack : display.result().resolveForStacks(context)) {
				if (!stack.isEmpty()) {
					results.add(stack.getItem());
				}
			}
		}
		// A recipe that only modifies an item it accepts as input (armor trims, dyeing leather armor or
		// bundles, ...) produces nothing new: its outputs do not turn magnetic because of its other inputs.
		for (Set<Item> alternatives : ingredients) {
			results.removeAll(alternatives);
		}
		return results.isEmpty() ? null : new Edge(ingredients, results);
	}

	private static final class Edge {
		final List<Set<Item>> ingredients;
		final Set<Item> results;
		boolean done;

		Edge(List<Set<Item>> ingredients, Set<Item> results) {
			this.ingredients = ingredients;
			this.results = results;
		}

		/** True when some ingredient slot accepts ONLY magnetic items (a magnetic ingredient is required). */
		boolean usesAny(Set<Item> magnetic) {
			for (Set<Item> alternatives : this.ingredients) {
				if (magnetic.containsAll(alternatives)) {
					return true;
				}
			}
			return false;
		}
	}

}

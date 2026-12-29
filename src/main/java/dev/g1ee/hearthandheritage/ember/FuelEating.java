package dev.g1ee.hearthandheritage.ember;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;

/**
 * An Ember can eat everything a furnace can burn, other mods' fuel included. Right click eats it whenever the
 * item itself does nothing with that click: a block is still placed when looking at one, a bow with arrows still
 * shoots. What always does something (a fishing rod, a wooden spear) is eaten while crouching.
 *
 * <p>The items are not food, so {@code ItemStackMixin} asks here while someone is eating one. Both sides run this.
 */
public final class FuelEating {
	/** Looks, sounds and lasts like normal food. */
	private static final Consumable AS_FOOD = Consumable.builder().build();

	/** On someone who is eating fuel. Their own client knows by itself, and may be a moment ahead. */
	private static final AttachmentType<Boolean> EATING = AttachmentRegistry.create(HearthAndHeritage.id("eating_fuel"),
			builder -> builder.syncWith(ByteBufCodecs.BOOL.cast(), AttachmentSyncPredicate.allButTarget()));

	private FuelEating() {
	}

	static void init() {
		// Loading the class registers the attachment, which has to happen on both sides at startup.
	}

	public static boolean isEating(LivingEntity entity) {
		return entity.hasAttached(EATING);
	}

	public static boolean canEat(Player player, ItemStack stack) {
		return !stack.isEmpty() && Ember.isActive(player) && player.level().fuelValues().isFuel(stack);
	}

	/** Whether the player means to eat this instead of using it the normal way. */
	public static boolean eatsInsteadOfUsing(Player player, ItemStack stack) {
		return player.isSecondaryUseActive() && (stack.getItem() instanceof FishingRodItem || stack.has(DataComponents.KINETIC_WEAPON))
				&& canEat(player, stack);
	}

	public static boolean start(Player player, InteractionHand hand) {
		if (player.isUsingItem()) {
			return false;
		}
		player.setAttached(EATING, true); // first: it decides how long using the item takes
		player.startUsingItem(hand);
		return true;
	}

	/** Called whenever someone stops using an item, for any reason. */
	public static void onStopUsing(LivingEntity entity) {
		if (isEating(entity)) {
			entity.removeAttached(EATING);
		}
	}

	public static int duration() {
		return AS_FOOD.consumeTicks();
	}

	public static void tick(LivingEntity entity, ItemStack stack, int ticksRemaining) {
		if (AS_FOOD.shouldEmitParticlesAndSounds(ticksRemaining)) {
			AS_FOOD.emitParticlesAndSounds(entity.getRandom(), entity, stack, 5);
		}
	}

	/** Eats one. Returns what is left in the hand. */
	public static ItemStack finish(Level level, LivingEntity entity, ItemStack stack) {
		int burnTicks = level.fuelValues().burnDuration(stack);
		AS_FOOD.emitParticlesAndSounds(entity.getRandom(), entity, stack, 16);
		entity.gameEvent(GameEvent.EAT);
		if (entity instanceof ServerPlayer player) {
			player.awardStat(Stats.ITEM_USED.get(stack.getItem()));
			EmberServer.addFuel(player, burnTicks);
		}
		ItemStackTemplate remainder = stack.getItem().getCraftingRemainder(); // the bucket of a lava bucket
		if (entity.hasInfiniteMaterials()) {
			return stack;
		}
		stack.shrink(1);
		if (remainder == null) {
			return stack;
		}
		if (stack.isEmpty()) {
			return remainder.create();
		}
		if (entity instanceof ServerPlayer player) {
			player.getInventory().placeItemBackInInventory(remainder.create());
		}
		return stack;
	}
}

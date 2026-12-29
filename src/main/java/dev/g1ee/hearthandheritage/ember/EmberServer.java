package dev.g1ee.hearthandheritage.ember;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.network.EmberFuelPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.food.FoodConstants;

import java.util.Map;

/** Server side of Ember: the fuel, and what being ignited does. The fuel is lost on death. */
public final class EmberServer {
	private static final AttachmentType<EmberFuel> FUEL = AttachmentRegistry.create(HearthAndHeritage.id("ember_fuel"),
			builder -> builder.persistent(EmberFuel.CODEC));

	/** How often the client is told how much is left, in case it counted differently. */
	private static final int SYNC_INTERVAL = 100;

	/** While ignited. Each is as strong as level I of the matching potion effect, but no effect is involved. */
	private static final Map<Holder<Attribute>, AttributeModifier> BUFF = Map.of(
			Attributes.BLOCK_BREAK_SPEED, new AttributeModifier(Ember.ID, 0.2, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
			Attributes.ATTACK_DAMAGE, new AttributeModifier(Ember.ID, 3.0, AttributeModifier.Operation.ADD_VALUE),
			Attributes.JUMP_STRENGTH, new AttributeModifier(Ember.ID, 0.1, AttributeModifier.Operation.ADD_VALUE),
			// So that landing after a higher jump does not hurt sooner.
			Attributes.SAFE_FALL_DISTANCE, new AttributeModifier(Ember.ID, 1.0, AttributeModifier.Operation.ADD_VALUE));

	private EmberServer() {
	}

	static void init() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				tick(player);
			}
		});
		ServerPlayerEvents.JOIN.register(EmberServer::sync);
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> sync(newPlayer));
	}

	/** Ticks the player's fuel still burns, 0 when they are not ignited or not an Ember. */
	public static int fuel(ServerPlayer player) {
		return Ember.isActive(player) ? player.getAttachedOrElse(FUEL, EmberFuel.NONE).ticks() : 0;
	}

	static void addFuel(ServerPlayer player, int ticks) {
		boolean wasIgnited = fuel(player) > 0;
		set(player, player.getAttachedOrElse(FUEL, EmberFuel.NONE).plus(ticks));
		if (!wasIgnited) {
			player.level().playSound(null, player.blockPosition(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.6F, 1.2F);
		}
		sync(player);
	}

	private static void set(ServerPlayer player, EmberFuel fuel) {
		player.setAttached(FUEL, fuel.ticks() == 0 ? null : fuel);
	}

	private static void tick(ServerPlayer player) {
		boolean ignited = fuel(player) > 0;
		if (ignited && player.isAlive() && !player.isSpectator() && !TimeFreeze.isFrozen(player)) {
			set(player, player.getAttachedOrElse(FUEL, EmberFuel.NONE).burn(Ember.breath(player).isPresent() ? 2 : 1));
			player.getFoodData().setFoodLevel(FoodConstants.MAX_FOOD);
			player.getFoodData().setSaturation(FoodConstants.MAX_SATURATION);
			ignited = fuel(player) > 0;
			if (!ignited) {
				player.level().playSound(null, player.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.4F, 1.4F);
				sync(player);
			} else if (player.tickCount % SYNC_INTERVAL == 0) {
				sync(player);
			}
		}
		boolean buffed = ignited;
		BUFF.forEach((attribute, modifier) -> {
			AttributeInstance instance = player.getAttribute(attribute);
			if (instance != null && instance.hasModifier(modifier.id()) != buffed) {
				if (buffed) {
					instance.addTransientModifier(modifier);
				} else {
					instance.removeModifier(modifier.id());
				}
			}
		});
	}

	private static void sync(ServerPlayer player) {
		EmberFuel fuel = player.getAttachedOrElse(FUEL, EmberFuel.NONE);
		ModNetworking.send(player, new EmberFuelPayload(fuel.ticks(), fuel.full()));
	}

	/** Replaces the player's fuel. */
	public static void setFuelForTest(ServerPlayer player, int ticks) {
		HearthAndHeritage.requireDevelopment();
		set(player, new EmberFuel(ticks, ticks));
		sync(player);
	}
}

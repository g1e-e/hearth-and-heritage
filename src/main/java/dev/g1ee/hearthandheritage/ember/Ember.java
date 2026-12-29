package dev.g1ee.hearthandheritage.ember;

import com.mojang.serialization.Codec;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.Abilities;
import dev.g1ee.hearthandheritage.heritage.Heritage;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.Optional;

/**
 * The Ember heritage. An Ember eats fuel, breathes fire, and is stronger while the fuel burns.
 *
 * <p>This class holds what both sides share. {@link EmberServer} keeps the fuel, {@link FuelEating} is about
 * eating it, {@link SoulEmber} the evolution, {@link FireBreath} is the ability and {@link FireLighting} what the flame does to blocks.
 */
public final class Ember {
	public static final Identifier ID = HearthAndHeritage.id("ember");
	public static final FireBreath FIRE_BREATH = Abilities.register(HearthAndHeritage.id("fire_breath"), new FireBreath());
	public static final Heritage HERITAGE = Heritages.registerBasic(new Heritage(ID, Optional.of(FIRE_BREATH.id())));

	/** How far the flame reaches, in blocks: with only the spark, and while ignited. */
	public static final double SPARK_REACH = 3.0;
	public static final double IGNITED_REACH = 6.0;

	/** On a player who breathes fire: whether they are ignited. Every client draws the flame from this. */
	private static final AttachmentType<Boolean> BREATH = AttachmentRegistry.create(HearthAndHeritage.id("ember_breath"),
			builder -> builder.syncWith(ByteBufCodecs.BOOL.cast(), AttachmentSyncPredicate.all()));

	/** On a player whose Ember has evolved into a Soul Ember, for good. Synced to everyone for the color of the flame. */
	private static final AttachmentType<Boolean> SOUL = AttachmentRegistry.create(HearthAndHeritage.id("soul_ember"),
			builder -> builder.persistent(Codec.BOOL).copyOnDeath().syncWith(ByteBufCodecs.BOOL.cast(), AttachmentSyncPredicate.all()));

	private Ember() {
	}

	/** Loads the class, which registers the heritage and its ability. */
	public static void init() {
		FuelEating.init();
		SoulEmber.init();
		EmberServer.init();
	}

	/** Whether this is the player's heritage right now. Works on the client for its own player. */
	public static boolean isActive(LivingEntity entity) {
		return entity instanceof Player player && Heritages.active(player) == HERITAGE;
	}

	/** Whether the player's Ember is a Soul Ember. Stays true while they hold another heritage. */
	public static boolean isSoul(Player player) {
		return player.hasAttached(SOUL);
	}

	static void setSoul(Player player) {
		player.setAttached(SOUL, true);
	}

	public static Component displayName(boolean soul) {
		return soul ? Component.translatable("heritage.hearth_and_heritage.ember.evolved") : HERITAGE.displayName();
	}

	/** Whether the player is breathing fire, and if so whether they are ignited. */
	public static Optional<Boolean> breath(Player player) {
		return Optional.ofNullable(player.getAttached(BREATH));
	}

	static void setBreath(Player player, Optional<Boolean> ignited) {
		if (!breath(player).equals(ignited)) {
			player.setAttached(BREATH, ignited.orElse(null));
		}
	}

	public static double reach(boolean ignited) {
		return ignited ? IGNITED_REACH : SPARK_REACH;
	}
}

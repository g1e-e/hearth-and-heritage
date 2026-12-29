package dev.g1ee.hearthandheritage.ember;

import com.mojang.serialization.Codec;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.biome.Biomes;

/**
 * How an Ember evolves into a Soul Ember: by staying ignited in a soul sand valley for {@link #EVOLVE_TICKS} without a
 * break. Leaving the biome, running out of fuel or dying starts it over. A Soul Ember's fuel lasts longer and
 * their fire and hits do more damage; the evolution is never lost.
 */
public final class SoulEmber {
	/** 2 minutes and 40 seconds. */
	public static final int EVOLVE_TICKS = 3200;
	/** How many times as long the same fuel lasts. */
	static final int FUEL_FACTOR = 2;
	/** What the flame's damage is multiplied by: as much as soul fire hurts more than fire. */
	static final float DAMAGE_FACTOR = 2.0F;

	/** Ticks done so far. Kept when leaving the game, which leaves the fuel as it is too. */
	private static final AttachmentType<Integer> PROGRESS = AttachmentRegistry.create(HearthAndHeritage.id("soul_ember_progress"),
			builder -> builder.persistent(Codec.INT));

	private SoulEmber() {
	}

	static void init() {
		// Loading the class registers the attachment.
	}

	/** From 0 to {@link #EVOLVE_TICKS}, which means evolved. */
	public static int progress(ServerPlayer player) {
		return Ember.isSoul(player) ? EVOLVE_TICKS : player.getAttachedOrElse(PROGRESS, 0);
	}

	/** One tick of an ignited Ember. Returns whether the client has to be told right away. */
	static boolean tick(ServerPlayer player) {
		if (Ember.isSoul(player)) {
			return false;
		}
		if (!player.level().getBiome(player.blockPosition()).is(Biomes.SOUL_SAND_VALLEY)) {
			return reset(player);
		}
		int progress = progress(player) + 1;
		if (progress >= EVOLVE_TICKS) {
			evolve(player);
			return true;
		}
		player.setAttached(PROGRESS, progress);
		if (player.getRandom().nextInt(EVOLVE_TICKS) < progress) { // more and more souls gather
			player.level().sendParticles(ParticleTypes.SOUL_FIRE_FLAME, player.getX(), player.getY() + 0.9, player.getZ(), 1, 0.4, 0.6, 0.4, 0.01);
		}
		return progress == 1;
	}

	/** Returns whether there was any progress to lose. */
	static boolean reset(ServerPlayer player) {
		return player.removeAttached(PROGRESS) != null;
	}

	private static void evolve(ServerPlayer player) {
		player.removeAttached(PROGRESS);
		Ember.setSoul(player);
		EmberServer.stretchFuel(player, FUEL_FACTOR);
		player.sendSystemMessage(Component.translatable("heritage.hearth_and_heritage.ember.evolve", Ember.displayName(true)));
		player.level().playSound(null, player.blockPosition(), SoundEvents.SOUL_ESCAPE.value(), SoundSource.PLAYERS, 1.5F, 0.7F);
		player.level().playSound(null, player.blockPosition(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.0F, 0.6F);
		player.level().sendParticles(ParticleTypes.SOUL_FIRE_FLAME, player.getX(), player.getY() + 1.0, player.getZ(), 80, 0.4, 0.8, 0.4, 0.08);
		player.level().sendParticles(ParticleTypes.SOUL, player.getX(), player.getY() + 0.5, player.getZ(), 20, 0.6, 0.4, 0.6, 0.05);
	}

	public static void evolveForTest(ServerPlayer player) {
		HearthAndHeritage.requireDevelopment();
		Ember.setSoul(player);
	}

	/** As if the player had been at it for this long. */
	public static void setProgressForTest(ServerPlayer player, int ticks) {
		HearthAndHeritage.requireDevelopment();
		player.setAttached(PROGRESS, ticks);
	}
}

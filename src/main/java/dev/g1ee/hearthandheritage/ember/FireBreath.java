package dev.g1ee.hearthandheritage.ember;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.ability.HeldAbility;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;

/**
 * Hold the button to breathe a stream of fire. With only the spark it is short and weak. While ignited it reaches
 * further, sets what it hits on fire and lights blocks (see {@link FireLighting}). It does not work under water.
 */
public final class FireBreath extends HeldAbility {
	private static final ResourceKey<DamageType> DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE, HearthAndHeritage.id("fire_breath"));
	private static final float SPARK_DAMAGE = 1.0F;
	private static final float IGNITED_DAMAGE = 2.0F;
	private static final float BURN_SECONDS = 4.0F;
	/** Mobs cannot be hurt again sooner than this anyway. */
	private static final int DAMAGE_INTERVAL = 10;
	private static final int LIGHT_INTERVAL = 4;
	/** How long the flame takes to get where it burns something. */
	private static final int TRAVEL_TICKS = 4;
	private static final int SOUND_INTERVAL = 6;
	/** Half the width of the stream. */
	private static final double WIDTH = 0.4;

	FireBreath() {
		super(0, 8);
	}

	private static boolean canBreathe(ServerPlayer player) {
		return !player.isEyeInFluid(FluidTags.WATER) && !TimeFreeze.isFrozen(player);
	}

	@Override
	public boolean start(ServerPlayer player) {
		return canBreathe(player);
	}

	@Override
	public boolean tick(ServerPlayer player, int ticks) {
		if (!canBreathe(player)) {
			return false;
		}
		ServerLevel level = player.level();
		int fuel = EmberServer.fuel(player);
		boolean ignited = fuel > 0;
		Ember.setBreath(player, Optional.of(ignited));
		if (ticks % SOUND_INTERVAL == 0) {
			level.playSound(null, player.getX(), player.getEyeY(), player.getZ(), SoundEvents.FIRE_AMBIENT, SoundSource.PLAYERS,
					ignited ? 1.2F : 0.6F, ignited ? 1.0F : 1.5F);
		}
		int burning = ticks - TRAVEL_TICKS;
		if (burning < 0) {
			return true;
		}
		Vec3 from = player.getEyePosition();
		Vec3 to = end(player, ignited);
		if (burning % DAMAGE_INTERVAL == 0) {
			burn(level, player, from, to, ignited);
		}
		if (ignited && burning % LIGHT_INTERVAL == 0) {
			FireLighting.alongStream(level, player, from, to, fuel, true);
			// The stream is wider than a point, so what it visibly covers lights up without perfect aim.
			Vec3 side = player.getLookAngle().cross(player.getUpVector(1.0F)).scale(WIDTH);
			Vec3 up = player.getUpVector(1.0F).scale(WIDTH);
			for (Vec3 offset : List.of(side, side.reverse(), up, up.reverse())) {
				FireLighting.alongStream(level, player, from, end(player, ignited, offset), fuel, false);
			}
		}
		return true;
	}

	@Override
	public void stop(ServerPlayer player) {
		Ember.setBreath(player, Optional.empty());
	}

	/** Where the stream ends: at the first solid block or fluid, or at its full reach. Also for drawing it. */
	public static Vec3 end(Player player, boolean ignited) {
		return end(player, ignited, Vec3.ZERO);
	}

	private static Vec3 end(Player player, boolean ignited, Vec3 offset) {
		Vec3 from = player.getEyePosition();
		Vec3 to = from.add(player.getLookAngle().scale(Ember.reach(ignited))).add(offset);
		return player.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player)).getLocation();
	}

	private static void burn(ServerLevel level, ServerPlayer player, Vec3 from, Vec3 to, boolean ignited) {
		DamageSource source = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(DAMAGE), player);
		for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, new AABB(from, to).inflate(WIDTH + 1.0), target -> canBurn(player, target))) {
			AABB box = target.getBoundingBox().inflate(WIDTH);
			if (!box.contains(from) && box.clip(from, to).isEmpty()) {
				continue;
			}
			if (ignited && !target.fireImmune()) {
				target.igniteForSeconds(BURN_SECONDS); // before the damage, so that what it kills drops cooked meat
			}
			target.hurtServer(level, source, (ignited ? IGNITED_DAMAGE : SPARK_DAMAGE) * (Ember.isSoul(player) ? SoulEmber.DAMAGE_FACTOR : 1.0F));
		}
	}

	private static boolean canBurn(ServerPlayer player, LivingEntity target) {
		return target != player && target.isAlive() && !target.isSpectator() && !target.isInvulnerable() && !(target instanceof ArmorStand)
				&& !target.isPassengerOfSameVehicle(player) && !TimeFreeze.isFrozen(target)
				&& (!(target instanceof Player other) || !other.isCreative() && player.canHarmPlayer(other));
	}
}

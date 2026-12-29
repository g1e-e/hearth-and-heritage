package dev.g1ee.hearthandheritage.client.ember;

import dev.g1ee.hearthandheritage.ember.FireBreath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Draws the fire a player breathes, from their mouth to where it ends. */
final class FlameStream {
	private static final int SPARK_PUFFS = 4;
	private static final int IGNITED_PUFFS = 14;
	private static final int LIFETIME = 9;
	/** How far a puff gets in its lifetime at a speed of 1. */
	private static final double TRAVEL = (1.0 - Math.pow(FirePuff.FRICTION, LIFETIME)) / (1.0 - FirePuff.FRICTION);

	private FlameStream() {
	}

	static void spawn(Minecraft minecraft, ClientLevel level, Player player, boolean ignited, boolean soul) {
		RandomSource random = level.getRandom();
		Vec3 look = player.getLookAngle();
		Vec3 mouth = player.getEyePosition().add(look.scale(0.35)).add(player.getUpVector(1.0F).scale(-0.2));
		Vec3 way = FireBreath.end(player, ignited).subtract(mouth);
		if (way.dot(look) < 0.3) {
			way = look.scale(0.3); // right up against a wall
		}
		double length = way.length();
		Vec3 moving = player.getKnownMovement();
		double spread = ignited ? 0.07 : 0.05;
		for (int i = 0; i < (ignited ? IGNITED_PUFFS : SPARK_PUFFS); i++) {
			Vec3 to = way.scale(0.75 + 0.25 * random.nextDouble())
					.add(new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).scale(spread * length));
			Vec3 speed = to.scale(1.0 / TRAVEL).add(moving);
			Vec3 at = mouth.add(speed.scale(random.nextDouble())); // or they would come in rows, one per tick
			float size = ignited ? 0.35F + 0.35F * random.nextFloat() : 0.15F + 0.15F * random.nextFloat();
			minecraft.particleEngine.add(new FirePuff(level, at, speed, LIFETIME - 2 + random.nextInt(4), size, soul, random));
		}
		if (ignited && random.nextInt(3) == 0) {
			Vec3 end = mouth.add(way);
			level.addParticle(ParticleTypes.SMOKE, end.x, end.y, end.z, 0.0, 0.05, 0.0);
		}
	}
}

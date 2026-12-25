package dev.g1ee.hearthandheritage.client.timefreeze;

import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import dev.g1ee.hearthandheritage.client.mixin.timefreeze.ParticleAccessor;
import dev.g1ee.hearthandheritage.client.mixin.timefreeze.ParticleEngineAccessor;
import dev.g1ee.hearthandheritage.timefreeze.BoxSwap;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.core.Vec3i;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.WeakHashMap;

/** Particles hang in the air exactly where they were, and no new ones appear. */
public final class FrozenParticles {
	/** How far between two ticks each particle was when time stopped. */
	private static final Map<Particle, Float> STOPPED_AT = new WeakHashMap<>();

	private FrozenParticles() {
	}

	public static boolean isFrozen(Particle particle) {
		if (!ClientFreeze.isActive()) {
			return false;
		}
		ParticleAccessor at = (ParticleAccessor) particle;
		return at.hearthAndHeritage$level() != null
				&& TimeFreeze.isFrozen(at.hearthAndHeritage$level(), at.hearthAndHeritage$x(), at.hearthAndHeritage$y(), at.hearthAndHeritage$z());
	}

	/** Smoke and the like goes along with what it is around. */
	static void swap(Minecraft minecraft, FreezeBox box, Vec3i offset) {
		for (ParticleGroup<?> group : ((ParticleEngineAccessor) minecraft.particleEngine).hearthAndHeritage$particles().values()) {
			for (Particle particle : group.getAll()) {
				ParticleAccessor at = (ParticleAccessor) particle;
				Vec3i step = BoxSwap.step(box, offset, new Vec3(at.hearthAndHeritage$x(), at.hearthAndHeritage$y(), at.hearthAndHeritage$z()));
				if (!step.equals(Vec3i.ZERO)) {
					move(at, step.getX(), step.getY(), step.getZ());
					particle.setBoundingBox(particle.getBoundingBox().move(step.getX(), step.getY(), step.getZ()));
				}
			}
		}
	}

	private static void move(ParticleAccessor at, double x, double y, double z) {
		at.hearthAndHeritage$setX(at.hearthAndHeritage$x() + x);
		at.hearthAndHeritage$setY(at.hearthAndHeritage$y() + y);
		at.hearthAndHeritage$setZ(at.hearthAndHeritage$z() + z);
		at.hearthAndHeritage$setOldX(at.hearthAndHeritage$oldX() + x);
		at.hearthAndHeritage$setOldY(at.hearthAndHeritage$oldY() + y);
		at.hearthAndHeritage$setOldZ(at.hearthAndHeritage$oldZ() + z);
	}

	/** Draws a particle where it is on its way after a swap. */
	public static void inFlight(Particle particle, Runnable draw) {
		if (!ClientFlight.isActive()) {
			draw.run();
			return;
		}
		ParticleAccessor at = (ParticleAccessor) particle;
		Vec3 off = ClientFlight.displacement(new Vec3(at.hearthAndHeritage$x(), at.hearthAndHeritage$y(), at.hearthAndHeritage$z()));
		move(at, off.x, off.y, off.z);
		draw.run();
		move(at, -off.x, -off.y, -off.z);
	}

	public static float partialTick(Particle particle, float partialTick) {
		if (isFrozen(particle)) {
			return STOPPED_AT.computeIfAbsent(particle, p -> partialTick);
		}
		if (!STOPPED_AT.isEmpty()) {
			STOPPED_AT.remove(particle);
		}
		return partialTick;
	}
}

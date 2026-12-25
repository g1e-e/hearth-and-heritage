package dev.g1ee.hearthandheritage.client.timefreeze;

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
					at.hearthAndHeritage$setX(at.hearthAndHeritage$x() + step.getX());
					at.hearthAndHeritage$setY(at.hearthAndHeritage$y() + step.getY());
					at.hearthAndHeritage$setZ(at.hearthAndHeritage$z() + step.getZ());
					at.hearthAndHeritage$setOldX(at.hearthAndHeritage$oldX() + step.getX());
					at.hearthAndHeritage$setOldY(at.hearthAndHeritage$oldY() + step.getY());
					at.hearthAndHeritage$setOldZ(at.hearthAndHeritage$oldZ() + step.getZ());
					particle.setBoundingBox(particle.getBoundingBox().move(step.getX(), step.getY(), step.getZ()));
				}
			}
		}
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

package dev.g1ee.hearthandheritage.worldheart;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.phys.Vec3;

/**
 * How the World Heart is made: a dragon egg on top of an active beacon, and lightning striking within
 * {@link #RADIUS} blocks of the egg. The egg becomes the World Heart; the beacon stays.
 */
public final class WorldHeartRitual {
	public static final int RADIUS = 5;
	private static final double HOP_SPEED = 0.12;

	private WorldHeartRitual() {
	}

	/** Whether a dragon egg sits right on top of this beacon. The beam is black while it does. */
	public static boolean hasEgg(BlockGetter level, BlockPos beacon) {
		return level.getBlockState(beacon.above()).is(Blocks.DRAGON_EGG);
	}

	/** Called once for every lightning bolt, whatever caused it, with the block position it came down at. */
	public static void onLightning(ServerLevel level, BlockPos strike) {
		for (BlockPos egg : BlockPos.withinManhattan(strike, RADIUS, RADIUS, RADIUS)) {
			BlockPos beacon = egg.below();
			if (egg.closerThan(strike, RADIUS + 0.01) && hasEgg(level, beacon)
					&& level.getBlockEntity(beacon) instanceof BeaconBlockEntity entity && !entity.getBeamSections().isEmpty()) {
				transform(level, egg.immutable());
			}
		}
	}

	private static void transform(ServerLevel level, BlockPos egg) {
		level.removeBlock(egg, false);
		Vec3 center = egg.getCenter();
		// It hops off the beacon in a random direction: left where the egg was, the beam would hide it.
		float angle = level.getRandom().nextFloat() * Mth.TWO_PI;
		ItemEntity heart = new ItemEntity(level, center.x, egg.getY() + 0.1, center.z, new ItemStack(WorldHeart.ITEM),
				Mth.cos(angle) * HOP_SPEED, 0.25, Mth.sin(angle) * HOP_SPEED);
		// The same bolt goes on to burn and damage everything near it, and there is only one dragon egg to lose.
		heart.setInvulnerable(true);
		heart.setUnlimitedLifetime();
		heart.setDefaultPickUpDelay();
		level.addFreshEntity(heart);
		level.sendParticles(ParticleTypes.REVERSE_PORTAL, center.x, center.y, center.z, 150, 0.3, 0.3, 0.3, 0.3);
		level.playSound(null, egg, SoundEvents.END_PORTAL_SPAWN, SoundSource.BLOCKS, 1.0F, 1.0F);
	}
}

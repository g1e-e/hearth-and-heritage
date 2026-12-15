package dev.g1ee.hhtest.dummymod;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** The modded projectile: on a block hit it builds a gold block, but only if it is a real pebble (its item). */
public class PebbleProjectile extends ThrowableItemProjectile {
	/** The behaviour item the last pebble hit with (what {@link #getItem()} returned server-side). */
	public static volatile ItemStack lastHitItem = ItemStack.EMPTY;

	public PebbleProjectile(EntityType<? extends PebbleProjectile> type, Level level) {
		super(type, level);
	}

	public PebbleProjectile(Level level, LivingEntity owner, ItemStack stack) {
		super(DummyMod.PEBBLE_ENTITY, owner, level, stack);
	}

	@Override
	protected Item getDefaultItem() {
		return DummyMod.PEBBLE;
	}

	@Override
	protected void onHitBlock(BlockHitResult hit) {
		super.onHitBlock(hit);
		if (!this.level().isClientSide()) {
			lastHitItem = this.getItem().copy();
			if (this.getItem().is(DummyMod.PEBBLE)) {
				this.level().setBlockAndUpdate(hit.getBlockPos().relative(hit.getDirection()), Blocks.GOLD_BLOCK.defaultBlockState());
			}
		}
	}

	@Override
	protected void onHit(HitResult hit) {
		super.onHit(hit);
		if (!this.level().isClientSide()) {
			this.discard();
		}
	}
}

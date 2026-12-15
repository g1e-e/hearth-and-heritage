package dev.g1ee.hhtest.dummymod;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.level.Level;

/** Bow-like: hold to charge, release to fire a {@link DummyBolt}; costs 1 durability per shot. */
public class ChargeStaffItem extends Item {
	public ChargeStaffItem(Properties properties) {
		super(properties);
	}

	@Override
	public int getUseDuration(ItemStack stack, LivingEntity entity) {
		return 72000;
	}

	@Override
	public ItemUseAnimation getUseAnimation(ItemStack stack) {
		return ItemUseAnimation.BOW;
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		player.startUsingItem(hand);
		return InteractionResult.CONSUME;
	}

	@Override
	public boolean releaseUsing(ItemStack stack, Level level, LivingEntity entity, int remaining) {
		if (getUseDuration(stack, entity) - remaining < 5) {
			return false;
		}
		if (level instanceof ServerLevel serverLevel) {
			DummyBolt bolt = new DummyBolt(DummyMod.BOLT, serverLevel);
			bolt.setOwner(entity);
			bolt.setPos(entity.getX(), entity.getEyeY(), entity.getZ());
			bolt.requiredItem = this;
			serverLevel.addFreshEntity(bolt);
			stack.hurtAndBreak(1, entity, entity.getUsedItemHand());
		}
		return true;
	}
}

package dev.g1ee.hhtest.dummymod;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.level.Level;

/** Re-checks the hand every use tick (stops if it is no longer held) and counts the ticks. */
public class TickWandItem extends Item {
	public static int ticks;
	public static int handMismatches;

	public TickWandItem(Properties properties) {
		super(properties);
	}

	@Override
	public int getUseDuration(ItemStack stack, LivingEntity entity) {
		return 72000;
	}

	@Override
	public ItemUseAnimation getUseAnimation(ItemStack stack) {
		return ItemUseAnimation.SPYGLASS;
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		player.startUsingItem(hand);
		return InteractionResult.CONSUME;
	}

	@Override
	public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
		if (!entity.getMainHandItem().is(this) || !entity.getItemInHand(entity.getUsedItemHand()).is(this)) {
			handMismatches++;
			entity.stopUsingItem();
			return;
		}
		ticks++;
	}
}

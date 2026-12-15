package dev.g1ee.hhtest.dummymod;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * A modded throwable (no vanilla item class): spawns its own {@link PebbleProjectile} and shrinks
 * the stack itself, the way a typical content mod writes it.
 */
public class PebbleItem extends Item {
	public PebbleItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		if (level instanceof ServerLevel serverLevel) {
			PebbleProjectile pebble = new PebbleProjectile(serverLevel, player, stack);
			pebble.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, 1.5F, 0.0F);
			serverLevel.addFreshEntity(pebble);
		}
		if (!player.getAbilities().instabuild) {
			stack.shrink(1);
		}
		return InteractionResult.SUCCESS;
	}
}

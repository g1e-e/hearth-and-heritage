package dev.g1ee.hhtest.dummymod;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/** Fishing-rod-like: use casts a tethered {@link DummyBolt} that lives only while the rod is held; use again reels it in. */
public class TetherRodItem extends Item {
	public TetherRodItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (level instanceof ServerLevel serverLevel) {
			DummyBolt existing = DummyBolt.tetheredTo(player);
			if (existing != null) {
				existing.discard();
				player.getItemInHand(hand).hurtAndBreak(2, player, hand);
			} else {
				DummyBolt bolt = new DummyBolt(DummyMod.BOLT, serverLevel);
				bolt.setOwner(player);
				bolt.setPos(player.getX(), player.getEyeY(), player.getZ());
				bolt.requiredItem = this;
				bolt.tethered = true;
				serverLevel.addFreshEntity(bolt);
			}
		}
		return InteractionResult.SUCCESS;
	}
}

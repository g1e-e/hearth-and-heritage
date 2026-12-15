package dev.g1ee.hhtest.dummymod;

import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * A modded projectile. Tethered (FishingHook-style): discards itself on any tick its owner's main
 * hand does not hold {@link #requiredItem}. Greedy: tries to take the owner's main-hand item.
 */
public class DummyBolt extends Projectile {
	public @Nullable Item requiredItem;
	public boolean tethered;
	public boolean greedy;
	public ItemStack lastSeen = ItemStack.EMPTY;

	public DummyBolt(EntityType<? extends DummyBolt> type, Level level) {
		super(type, level);
		this.setNoGravity(true);
	}

	public static @Nullable DummyBolt tetheredTo(Player player) {
		for (DummyBolt bolt : player.level().getEntitiesOfClass(DummyBolt.class, player.getBoundingBox().inflate(64))) {
			if (bolt.tethered && bolt.getOwner() == player && !bolt.isRemoved()) {
				return bolt;
			}
		}
		return null;
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
	}

	@Override
	public void tick() {
		super.tick();
		if (!(this.getOwner() instanceof Player owner)) {
			return;
		}
		ItemStack held = owner.getMainHandItem();
		this.lastSeen = held.copy();
		if (this.greedy && this.level() instanceof ServerLevel level) {
			owner.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
			owner.spawnAtLocation(level, held);
			owner.getInventory().add(held);
			held.shrink(64);
		}
		if (this.tethered && (this.requiredItem == null || !held.is(this.requiredItem))) {
			this.discard();
		}
	}
}

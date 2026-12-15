package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.world.entity.EntityType;
import dev.g1ee.hhtest.dummymod.DummyBolt;
import dev.g1ee.hhtest.dummymod.DummyMod;
import dev.g1ee.hhtest.dummymod.TickWandItem;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

import java.util.List;

import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.cleanup;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.owner;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.setup;

/**
 * The Artifice item path is generic: items, projectiles and event listeners from an unrelated mod
 * (dev.g1ee.hhtest.dummymod, gametest source set only) get the Artifice item the way vanilla code
 * does, and still cannot take or duplicate it.
 */
public final class ModdedItemGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		if (!condition) {
			throw helper.assertionException(Component.literal(message));
		}
	}

	private static List<DummyBolt> bolts(GameTestHelper helper, ServerPlayer player) {
		return helper.getLevel().getEntitiesOfClass(DummyBolt.class, new AABB(player.blockPosition()).inflate(64));
	}

	private static int itemEntities(GameTestHelper helper, ServerPlayer player, Item item) {
		return helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(player.blockPosition()).inflate(64), e -> e.getItem().is(item)).size();
	}

	private static void use(GameTestHelper helper, ServerPlayer player) {
		player.gameMode.useItem(player, helper.getLevel(), player.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND);
	}

	private static void ticks(ServerPlayer player, int n) {
		for (int i = 0; i < n; i++) {
			player.doTick();
		}
	}

	private static void stickStays(GameTestHelper helper, ServerPlayer owner) {
		check(helper, owner.getInventory().getSelectedItem().is(Items.STICK) && owner.getInventory().getSelectedItem().getCount() == 1,
				"hotbar item changed: " + owner.getInventory().getSelectedItem());
	}

	private static void finish(GameTestHelper helper, ServerPlayer owner) {
		bolts(helper, owner).forEach(Entity::discard);
		DummyMod.WATCHED.remove(owner.getUUID());
		DummyMod.GREEDY_LISTENER.remove(owner.getUUID());
		cleanup(helper, owner);
	}

	@GameTest
	public void moddedChargeItemReleasesProjectile(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 1, new ItemStack(DummyMod.CHARGE_STAFF));
			use(helper, owner);
			check(helper, owner.isUsingItem(), "modded charge item did not start using");
			ticks(owner, 12);
			check(helper, owner.isUsingItem(), "modded charge stopped mid-charge");
			owner.releaseUsingItem();
			check(helper, bolts(helper, owner).size() == 1, "release spawned " + bolts(helper, owner).size() + " modded projectiles");
			check(helper, vault.get(1).is(DummyMod.CHARGE_STAFF) && vault.get(1).getDamageValue() == 0, "the Artifice staff lost durability on release: " + vault.get(1));
			check(helper, owner.getInventory().countItem(DummyMod.CHARGE_STAFF) == 0, "duplicated into the inventory");
			stickStays(helper, owner);
			helper.succeed();
		} finally {
			finish(helper, owner);
		}
	}

	@GameTest
	public void moddedTetheredProjectileSeesArtificeHand(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 0, new ItemStack(DummyMod.TETHER_ROD));
			use(helper, owner);
			List<DummyBolt> cast = bolts(helper, owner);
			check(helper, cast.size() == 1, "tether rod did not cast");
			DummyBolt bolt = cast.getFirst();
			for (int i = 0; i < 10; i++) {
				bolt.tick();
			}
			check(helper, !bolt.isRemoved(), "modded tethered projectile saw the hotbar stick instead of the Artifice rod (saw " + bolt.lastSeen + ")");
			check(helper, bolt.lastSeen.is(DummyMod.TETHER_ROD), "projectile read " + bolt.lastSeen);
			use(helper, owner); // reel in
			check(helper, bolt.isRemoved() && vault.get(0).getDamageValue() == 0, "reel in: removed=" + bolt.isRemoved() + " dmg=" + vault.get(0).getDamageValue());
			use(helper, owner);
			DummyBolt again = bolts(helper, owner).getFirst();
			ArtificeServer.toggleForTest(owner, false); // now the stick is in the hand
			again.tick();
			check(helper, again.isRemoved(), "tether survived after the rod stopped being the main hand");
			stickStays(helper, owner);
			helper.succeed();
		} finally {
			finish(helper, owner);
		}
	}

	@GameTest
	public void moddedUseTickHandCheckKeepsUsing(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			setup(helper, owner, new ItemStack(Items.STICK), 2, new ItemStack(DummyMod.TICK_WAND));
			TickWandItem.ticks = 0;
			TickWandItem.handMismatches = 0;
			use(helper, owner);
			ticks(owner, 15);
			check(helper, owner.isUsingItem(), "onUseTick hand check stopped the use (mismatches " + TickWandItem.handMismatches + ")");
			check(helper, TickWandItem.ticks >= 14 && TickWandItem.handMismatches == 0, "use ticks " + TickWandItem.ticks + ", mismatches " + TickWandItem.handMismatches);
			ArtificeServer.selectForTest(owner, 3); // another Artifice slot: the use must stop
			ticks(owner, 2);
			check(helper, !owner.isUsingItem(), "use continued after switching Artifice slot");
			helper.succeed();
		} finally {
			finish(helper, owner);
		}
	}

	@GameTest
	public void dataComponentConsumableWithCooldown(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 1, new ItemStack(DummyMod.RATION));
			use(helper, owner);
			check(helper, owner.isUsingItem(), "component-only consumable did not start");
			ticks(owner, 25);
			check(helper, !owner.isUsingItem(), "consumable never finished");
			check(helper, vault.get(1).is(DummyMod.RATION) && vault.get(1).getCount() == 1, "the Artifice ration was used up: " + vault.get(1));
			check(helper, owner.getCooldowns().isOnCooldown(vault.get(1)), "use_cooldown component not applied");
			check(helper, owner.getInventory().countItem(DummyMod.RATION) == 0, "duplicated into the inventory");
			UseItemGameTests.stickPaid(helper, owner);
			helper.succeed();
		} finally {
			finish(helper, owner);
		}
	}

	@GameTest
	public void dataComponentBlocksAttacksAndKineticOnPlainItem(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ItemStack blocker = new ItemStack(DummyMod.PLAIN);
			blocker.set(DataComponents.BLOCKS_ATTACKS, new ItemStack(Items.SHIELD).get(DataComponents.BLOCKS_ATTACKS));
			setup(helper, owner, new ItemStack(Items.STICK), 1, blocker);
			use(helper, owner);
			ticks(owner, 10);
			check(helper, owner.isUsingItem() && owner.isBlocking(), "blocks_attacks on a plain item does not block from Artifice");
			owner.releaseUsingItem();

			ItemStack lance = new ItemStack(DummyMod.PLAIN);
			lance.set(DataComponents.KINETIC_WEAPON, new ItemStack(Items.IRON_SPEAR).get(DataComponents.KINETIC_WEAPON));
			lance.set(DataComponents.USE_EFFECTS, new ItemStack(Items.IRON_SPEAR).get(DataComponents.USE_EFFECTS));
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 2, lance);
			use(helper, owner);
			ticks(owner, 8);
			check(helper, owner.isUsingItem(), "kinetic_weapon on a plain item does not charge from Artifice");
			check(helper, vault.get(2).is(DummyMod.PLAIN), "lance left the vault");
			stickStays(helper, owner);
			helper.succeed();
		} finally {
			finish(helper, owner);
		}
	}

	@GameTest
	public void fabricEventsSeeArtificeItemButCannotTakeIt(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 1, new ItemStack(DummyMod.CHARGE_STAFF));
			DummyMod.WATCHED.add(owner.getUUID());
			DummyMod.USE_EVENT_SAW.clear();
			DummyMod.ATTACK_EVENT_SAW.clear();
			use(helper, owner);
			check(helper, !DummyMod.USE_EVENT_SAW.isEmpty() && DummyMod.USE_EVENT_SAW.getLast().is(DummyMod.CHARGE_STAFF),
					"UseItemCallback saw " + DummyMod.USE_EVENT_SAW + " instead of the Artifice item");
			owner.releaseUsingItem();
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 1));
			ArtificeGameTests.fullyCharge(owner);
			owner.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
			owner.connection.handleAttack(new net.minecraft.network.protocol.game.ServerboundAttackPacket(zombie.getId()));
			check(helper, !DummyMod.ATTACK_EVENT_SAW.isEmpty() && DummyMod.ATTACK_EVENT_SAW.getLast().is(DummyMod.CHARGE_STAFF),
					"AttackEntityCallback saw " + DummyMod.ATTACK_EVENT_SAW + " instead of the Artifice item");

			// Same listeners, now trying to take what they see.
			DummyMod.GREEDY_LISTENER.add(owner.getUUID());
			use(helper, owner);
			owner.releaseUsingItem();
			ArtificeGameTests.fullyCharge(owner);
			owner.connection.handleAttack(new net.minecraft.network.protocol.game.ServerboundAttackPacket(zombie.getId()));
			check(helper, vault.get(1).is(DummyMod.CHARGE_STAFF) && vault.get(1).getCount() == 1, "listener took the Artifice item: " + vault.get(1));
			check(helper, itemEntities(helper, owner, DummyMod.CHARGE_STAFF) == 0, "listener dropped a copy of the Artifice item");
			check(helper, owner.getInventory().countItem(DummyMod.CHARGE_STAFF) == 0, "listener put a copy into the inventory");
			stickStays(helper, owner);
			helper.succeed();
		} finally {
			helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(owner.blockPosition()).inflate(64)).forEach(Entity::discard);
			finish(helper, owner);
		}
	}

	@GameTest
	public void greedyModdedEntityCannotTakeOrCopy(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 1, new ItemStack(Items.DIAMOND_SWORD));
			DummyBolt thief = new DummyBolt(DummyMod.BOLT, helper.getLevel());
			thief.setOwner(owner);
			thief.setPos(owner.position());
			thief.greedy = true;
			helper.getLevel().addFreshEntity(thief);
			for (int i = 0; i < 3; i++) {
				thief.tick();
			}
			check(helper, thief.lastSeen.is(Items.DIAMOND_SWORD), "modded entity read " + thief.lastSeen + ", not the Artifice item");
			check(helper, vault.get(1).is(Items.DIAMOND_SWORD) && vault.get(1).getCount() == 1 && vault.get(1).getDamageValue() == 0, "vault changed: " + vault.get(1));
			check(helper, itemEntities(helper, owner, Items.DIAMOND_SWORD) == 0, "a copy was dropped");
			check(helper, owner.getInventory().countItem(Items.DIAMOND_SWORD) == 0, "a copy entered the inventory");
			stickStays(helper, owner);
			helper.succeed();
		} finally {
			helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(owner.blockPosition()).inflate(64)).forEach(Entity::discard);
			finish(helper, owner);
		}
	}
}

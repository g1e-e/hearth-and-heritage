package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.world.entity.EntityType;
import dev.g1ee.hhtest.dummymod.DummyMod;
import dev.g1ee.hhtest.dummymod.PebbleProjectile;
import dev.g1ee.hhtest.dummymod.TonicItem;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.List;

import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.charge;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.cleanup;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.owner;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.setup;
import static dev.g1ee.hearthandheritage.heritage.artifice.UseItemGameTests.artificeIntact;
import static dev.g1ee.hearthandheritage.heritage.artifice.UseItemGameTests.showsItem;
import static dev.g1ee.hearthandheritage.heritage.artifice.UseItemGameTests.syncedItems;

/**
 * TIN-9: consuming Artifice actions are paid by exactly one of the selected vanilla hotbar item
 * (nothing in creative), the Artifice item is never used up or worn, projectiles show the vanilla
 * item while behaving like the Artifice item, and with an empty vanilla slot consuming actions do
 * nothing while everything else still works.
 */
public final class VanillaPaysGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		if (!condition) {
			throw helper.assertionException(Component.literal(message));
		}
	}

	private static ItemStack enchanted(GameTestHelper helper, Item item, ResourceKey<Enchantment> key, int level) {
		ItemStack stack = new ItemStack(item);
		stack.enchant(helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), level);
		return stack;
	}

	private static <T extends Entity> List<T> around(GameTestHelper helper, ServerPlayer player, Class<T> type) {
		return helper.getLevel().getEntitiesOfClass(type, new AABB(player.blockPosition()).inflate(64));
	}

	private static void use(GameTestHelper helper, ServerPlayer player) {
		player.gameMode.useItem(player, helper.getLevel(), player.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND);
	}

	private static InteractionResult useOn(GameTestHelper helper, ServerPlayer player, BlockPos rel, Direction face) {
		BlockPos abs = helper.absolutePos(rel);
		Vec3 at = Vec3.atCenterOf(abs).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
		return player.gameMode.useItemOn(player, helper.getLevel(), player.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND, new BlockHitResult(at, face, abs, false));
	}

	private static void ticks(ServerPlayer player, int n) {
		for (int i = 0; i < n; i++) {
			player.doTick();
		}
	}

	private static ItemStack hotbar(ServerPlayer player) {
		return player.getInventory().getSelectedItem();
	}

	private static void hotbarIs(GameTestHelper helper, ServerPlayer player, Item item, int count, String when) {
		ItemStack held = hotbar(player);
		boolean ok = count == 0 ? held.isEmpty() : held.is(item) && held.getCount() == count;
		check(helper, ok, when + ": vanilla hotbar item is " + held + ", expected " + count + " " + item);
	}

	/** Runs a projectile's hit as if it struck {@code rel}'s top face (vanilla onHit). */
	private static void hitBlock(GameTestHelper helper, Projectile projectile, BlockPos rel) {
		BlockPos abs = helper.absolutePos(rel);
		Vec3 top = Vec3.atCenterOf(abs).add(0, 0.5, 0);
		projectile.snapTo(top.x, top.y + 0.1, top.z, 0.0F, 0.0F);
		try {
			Method onHit = Projectile.class.getDeclaredMethod("onHit", HitResult.class);
			onHit.setAccessible(true);
			onHit.invoke(projectile, new BlockHitResult(top, Direction.UP, abs, false));
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	private static void floor(GameTestHelper helper) {
		for (int x = 0; x < 6; x++) {
			for (int z = 0; z < 6; z++) {
				helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
			}
		}
	}

	private static void clear(GameTestHelper helper, ServerPlayer player) {
		AABB box = new AABB(player.blockPosition()).inflate(64);
		helper.getLevel().getEntitiesOfClass(Projectile.class, box).forEach(Entity::discard);
		helper.getLevel().getEntitiesOfClass(ItemEntity.class, box).forEach(Entity::discard);
	}

	// --- throwing ---------------------------------------------------------------------------------

	@GameTest
	public void pearlThrownAsDirtConsumesDirtAndTeleports(GameTestHelper helper) {
		floor(helper);
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.DIRT, 3), 1, new ItemStack(Items.ENDER_PEARL));
			use(helper, owner);
			List<ThrownEnderpearl> pearls = around(helper, owner, ThrownEnderpearl.class);
			check(helper, pearls.size() == 1, "no pearl thrown");
			ThrownEnderpearl pearl = pearls.getFirst();
			check(helper, showsItem(pearl, Items.DIRT), "the pearl does not render as dirt: " + syncedItems(pearl));
			check(helper, pearl.getItem().is(Items.ENDER_PEARL), "the pearl's behaviour item is not the Artifice pearl");
			hotbarIs(helper, owner, Items.DIRT, 2, "after the throw");
			artificeIntact(helper, vault, 1, Items.ENDER_PEARL);
			check(helper, owner.getInventory().countItem(Items.ENDER_PEARL) == 0, "a pearl appeared in the inventory");
			Vec3 before = owner.position();
			hitBlock(helper, pearl, new BlockPos(4, 0, 4));
			Vec3 landing = helper.absoluteVec(new Vec3(4.5, 1.1, 4.5));
			check(helper, pearl.isRemoved(), "pearl not removed on impact");
			check(helper, owner.position().distanceTo(before) > 2.0 && owner.position().distanceTo(landing) < 1.0, "the player was not teleported to the impact: " + owner.position() + " (impact " + landing + ")");
			helper.succeed();
		} finally {
			clear(helper, owner);
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void emptyHandBlocksThrowing(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			Item[] throwables = {Items.SNOWBALL, Items.ENDER_PEARL, Items.EGG, Items.WIND_CHARGE, Items.SPLASH_POTION, DummyMod.PEBBLE};
			for (Item item : throwables) {
				ArtificeVault vault = setup(helper, owner, ItemStack.EMPTY, 1, new ItemStack(item));
				use(helper, owner);
				check(helper, around(helper, owner, Projectile.class).isEmpty(), item + " was thrown with an empty vanilla hand");
				check(helper, vault.get(1).is(item) && vault.get(1).getCount() == 1, item + ": Artifice stack changed: " + vault.get(1));
				check(helper, !owner.getCooldowns().isOnCooldown(vault.get(1)), item + ": cooldown started although nothing was thrown");
			}
			helper.succeed();
		} finally {
			clear(helper, owner);
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void creativeConsumesNothing(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.DIRT, 3), 1, new ItemStack(Items.SNOWBALL));
			owner.setGameMode(GameType.CREATIVE);
			use(helper, owner);
			check(helper, around(helper, owner, Snowball.class).size() == 1, "no snowball in creative");
			hotbarIs(helper, owner, Items.DIRT, 3, "creative throw");
			artificeIntact(helper, vault, 1, Items.SNOWBALL);
			helper.succeed();
		} finally {
			clear(helper, owner);
			cleanup(helper, owner);
		}
	}

	// --- tridents with an empty hand --------------------------------------------------------------

	@GameTest
	public void emptyHandTridentCannotBeThrownButMeleeAndRiptideWork(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, ItemStack.EMPTY, 2, enchanted(helper, Items.TRIDENT, Enchantments.LOYALTY, 3));
			charge(helper, owner, 15);
			owner.releaseUsingItem();
			check(helper, around(helper, owner, ThrownTrident.class).isEmpty(), "trident thrown with an empty vanilla hand");
			artificeIntact(helper, vault, 2, Items.TRIDENT);
			check(helper, !owner.isUsingItem(), "still using after the release");
			// Melee works with an empty vanilla hand.
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 1));
			float before = zombie.getHealth();
			ArtificeGameTests.fullyCharge(owner);
			owner.attack(zombie);
			check(helper, before - zombie.getHealth() >= 8.5F, "trident melee with an empty hand dealt " + (before - zombie.getHealth()));
			artificeIntact(helper, vault, 2, Items.TRIDENT);
			zombie.discard();
			// Riptide works with an empty vanilla hand.
			vault.set(2, enchanted(helper, Items.TRIDENT, Enchantments.RIPTIDE, 3));
			helper.getLevel().setBlock(owner.blockPosition(), Blocks.WATER.defaultBlockState(), 3);
			helper.getLevel().setBlock(owner.blockPosition().above(), Blocks.WATER.defaultBlockState(), 3);
			ticks(owner, 2);
			check(helper, owner.isInWaterOrRain(), "test setup: not in water");
			charge(helper, owner, 15);
			owner.releaseUsingItem();
			check(helper, owner.isAutoSpinAttack(), "riptide did not start with an empty vanilla hand");
			check(helper, around(helper, owner, ThrownTrident.class).isEmpty(), "riptide threw a trident");
			artificeIntact(helper, vault, 2, Items.TRIDENT);
			check(helper, hotbar(owner).isEmpty(), "something appeared in the vanilla hand");
			helper.succeed();
		} finally {
			helper.getLevel().setBlock(owner.blockPosition(), Blocks.AIR.defaultBlockState(), 3);
			helper.getLevel().setBlock(owner.blockPosition().above(), Blocks.AIR.defaultBlockState(), 3);
			clear(helper, owner);
			cleanup(helper, owner);
		}
	}

	// --- ammo ---------------------------------------------------------------------------------------

	@GameTest
	public void bowFiresTheVanillaItemAsTheArrow(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.DIRT, 5), 1, new ItemStack(Items.BOW));
			owner.getInventory().setItem(9, new ItemStack(Items.ARROW, 16)); // not used: only the hotbar item is ammo
			charge(helper, owner, 20);
			owner.releaseUsingItem();
			List<AbstractArrow> arrows = around(helper, owner, AbstractArrow.class);
			check(helper, arrows.size() == 1, "bow fired " + arrows.size() + " projectiles");
			AbstractArrow arrow = arrows.getFirst();
			check(helper, showsItem(arrow, Items.DIRT), "the arrow does not render as the dirt fired: " + syncedItems(arrow));
			hotbarIs(helper, owner, Items.DIRT, 4, "after the shot");
			check(helper, owner.getInventory().getItem(9).getCount() == 16, "inventory arrows were used");
			artificeIntact(helper, vault, 1, Items.BOW);
			arrow.setNoPhysics(true);
			arrow.pickup = AbstractArrow.Pickup.ALLOWED;
			arrow.playerTouch(owner);
			check(helper, arrow.isRemoved() && owner.getInventory().countItem(Items.DIRT) == 5, "picking the shot up did not give the dirt back");
			// Empty vanilla hand: the bow has no ammo.
			ArtificeVault again = setup(helper, owner, ItemStack.EMPTY, 1, new ItemStack(Items.BOW));
			owner.getInventory().setItem(9, new ItemStack(Items.ARROW, 16));
			use(helper, owner);
			ticks(owner, 20);
			owner.releaseUsingItem();
			check(helper, around(helper, owner, Arrow.class).isEmpty(), "the bow fired with an empty vanilla hand");
			artificeIntact(helper, again, 1, Items.BOW);
			helper.succeed();
		} finally {
			clear(helper, owner);
			cleanup(helper, owner);
		}
	}

	// --- eating -------------------------------------------------------------------------------------

	@GameTest(maxTicks = 100)
	public void eatingAppliesTheArtificeFoodAndUsesUpTheVanillaItem(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.DIRT, 2), 1, new ItemStack(Items.GOLDEN_APPLE));
			owner.getFoodData().setFoodLevel(4);
			use(helper, owner);
			check(helper, owner.isUsingItem(), "did not start eating");
			ticks(owner, 40);
			check(helper, !owner.isUsingItem(), "eating did not finish");
			check(helper, owner.hasEffect(MobEffects.ABSORPTION) && owner.hasEffect(MobEffects.REGENERATION), "the golden apple's effects were not applied");
			check(helper, owner.getFoodData().getFoodLevel() > 4, "no food from the Artifice apple");
			hotbarIs(helper, owner, Items.DIRT, 1, "after eating");
			artificeIntact(helper, vault, 1, Items.GOLDEN_APPLE);
			// Empty vanilla hand: eating does not start; dropping the vanilla item mid-meal stops it.
			setup(helper, owner, ItemStack.EMPTY, 1, new ItemStack(Items.BREAD));
			use(helper, owner);
			check(helper, !owner.isUsingItem(), "started eating with an empty vanilla hand");
			setup(helper, owner, new ItemStack(Items.DIRT), 1, new ItemStack(Items.BREAD));
			use(helper, owner);
			check(helper, owner.isUsingItem(), "did not start eating with dirt");
			owner.getInventory().setItem(0, ItemStack.EMPTY);
			ticks(owner, 3);
			check(helper, !owner.isUsingItem(), "kept eating after the vanilla hand was emptied");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	// --- placing and use-up items ------------------------------------------------------------------

	@GameTest
	public void artificeBlockPlacesAndTheVanillaItemPays(GameTestHelper helper) {
		floor(helper);
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.DIRT, 2), 3, new ItemStack(Items.COBBLESTONE));
			InteractionResult result = useOn(helper, owner, new BlockPos(3, 0, 3), Direction.UP);
			check(helper, result.consumesAction(), "placing failed: " + result);
			helper.assertBlockPresent(Blocks.COBBLESTONE, new BlockPos(3, 1, 3));
			hotbarIs(helper, owner, Items.DIRT, 1, "after placing");
			artificeIntact(helper, vault, 3, Items.COBBLESTONE);
			// Empty vanilla hand: nothing is placed, but a chest still opens.
			setup(helper, owner, ItemStack.EMPTY, 3, new ItemStack(Items.COBBLESTONE));
			useOn(helper, owner, new BlockPos(4, 0, 4), Direction.UP);
			check(helper, helper.getBlockState(new BlockPos(4, 1, 4)).isAir(), "placed a block with an empty vanilla hand");
			helper.setBlock(new BlockPos(2, 1, 4), Blocks.CHEST);
			useOn(helper, owner, new BlockPos(2, 1, 4), Direction.UP);
			check(helper, owner.containerMenu instanceof ChestMenu, "the chest did not open with an empty vanilla hand");
			owner.closeContainer();
			artificeIntact(helper, vault, 3, Items.COBBLESTONE);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void artificeWaterBucketPlacesWaterAndTheVanillaItemPays(GameTestHelper helper) {
		floor(helper);
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.DIRT, 2), 1, new ItemStack(Items.WATER_BUCKET));
			owner.setXRot(90.0F); // look straight down at the floor
			use(helper, owner);
			BlockPos feet = owner.blockPosition();
			check(helper, helper.getLevel().getFluidState(feet).is(Fluids.WATER), "no water placed at " + feet);
			hotbarIs(helper, owner, Items.DIRT, 1, "after emptying");
			check(helper, owner.getInventory().countItem(Items.BUCKET) == 0, "an empty bucket was handed out for the Artifice water bucket");
			artificeIntact(helper, vault, 1, Items.WATER_BUCKET);
			helper.getLevel().setBlock(feet, Blocks.AIR.defaultBlockState(), 3);
			// Paying with a vanilla water bucket leaves its own bucket, like using it would.
			setup(helper, owner, new ItemStack(Items.WATER_BUCKET), 1, new ItemStack(Items.WATER_BUCKET));
			use(helper, owner);
			check(helper, hotbar(owner).is(Items.BUCKET), "the vanilla water bucket did not leave its bucket: " + hotbar(owner));
			artificeIntact(helper, vault, 1, Items.WATER_BUCKET);
			helper.getLevel().setBlock(feet, Blocks.AIR.defaultBlockState(), 3);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	// --- no durability loss -------------------------------------------------------------------------

	@GameTest
	public void artificeItemsNeverLoseDurability(GameTestHelper helper) {
		floor(helper);
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 0, new ItemStack(Items.DIAMOND_SWORD));
			vault.set(1, new ItemStack(Items.IRON_PICKAXE));
			vault.set(2, new ItemStack(Items.FLINT_AND_STEEL));
			vault.set(3, new ItemStack(Items.SHEARS));
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 1));
			for (int i = 0; i < 3; i++) {
				ArtificeGameTests.fullyCharge(owner);
				owner.attack(zombie);
			}
			artificeIntact(helper, vault, 0, Items.DIAMOND_SWORD);
			ArtificeServer.selectForTest(owner, 1);
			helper.setBlock(new BlockPos(1, 1, 3), Blocks.STONE);
			check(helper, owner.gameMode.destroyBlock(helper.absolutePos(new BlockPos(1, 1, 3))), "mining failed");
			artificeIntact(helper, vault, 1, Items.IRON_PICKAXE);
			ArtificeServer.selectForTest(owner, 2);
			useOn(helper, owner, new BlockPos(4, 0, 1), Direction.UP);
			check(helper, helper.getBlockState(new BlockPos(4, 1, 1)).is(Blocks.FIRE), "flint and steel did not light");
			artificeIntact(helper, vault, 2, Items.FLINT_AND_STEEL);
			ArtificeServer.selectForTest(owner, 3);
			helper.setBlock(new BlockPos(3, 1, 3), Blocks.OAK_LEAVES);
			owner.gameMode.destroyBlock(helper.absolutePos(new BlockPos(3, 1, 3)));
			artificeIntact(helper, vault, 3, Items.SHEARS);
			check(helper, hotbar(owner).is(Items.STICK) && hotbar(owner).getCount() == 1, "non-consuming actions used the vanilla stick");
			helper.succeed();
		} finally {
			helper.setBlock(new BlockPos(4, 1, 1), Blocks.AIR);
			clear(helper, owner);
			cleanup(helper, owner);
		}
	}

	// --- empty vanilla hand: non-consuming actions (t744) ------------------------------------------

	@GameTest
	public void emptyHandSwordMeleeAndShieldBlocking(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, ItemStack.EMPTY, 0, new ItemStack(Items.DIAMOND_SWORD));
			vault.set(1, new ItemStack(Items.SHIELD));
			check(helper, hotbar(owner).isEmpty(), "test setup: vanilla hand not empty");
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 1));
			float before = zombie.getHealth();
			ArtificeGameTests.fullyCharge(owner);
			owner.attack(zombie);
			check(helper, before - zombie.getHealth() >= 6.5F, "sword melee with an empty hand dealt " + (before - zombie.getHealth()));
			artificeIntact(helper, vault, 0, Items.DIAMOND_SWORD);
			ArtificeServer.selectForTest(owner, 1);
			use(helper, owner);
			ticks(owner, 10);
			check(helper, owner.isUsingItem() && owner.isBlocking(), "shield does not block with an empty vanilla hand");
			owner.stopUsingItem();
			artificeIntact(helper, vault, 1, Items.SHIELD);
			check(helper, hotbar(owner).isEmpty(), "something appeared in the vanilla hand");
			helper.succeed();
		} finally {
			clear(helper, owner);
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void emptyHandTotemDoesNotProtect(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			for (int i = 0; i < 200 && !owner.connection.hasClientLoaded(); i++) {
				owner.connection.tickClientLoadTimeout(); // a fresh mock player is otherwise invulnerable
			}
			ArtificeVault vault = setup(helper, owner, ItemStack.EMPTY, 1, new ItemStack(Items.TOTEM_OF_UNDYING));
			owner.setHealth(1.0F);
			boolean hurt = owner.hurtServer(helper.getLevel(), owner.damageSources().generic(), 100.0F);
			check(helper, !owner.isAlive(), "the Artifice totem protected with nothing to pay with (hurt " + hurt + ", health " + owner.getHealth() + ", absorption " + owner.hasEffect(MobEffects.ABSORPTION) + ", vault " + vault.get(1) + ", hand " + owner.getMainHandItem() + ")");
			check(helper, vault.get(1).is(Items.TOTEM_OF_UNDYING), "the Artifice totem was used up");
			helper.succeed();
		} finally {
			clear(helper, owner);
			cleanup(helper, owner);
		}
	}

	// --- modded consumables (t745): nothing item-specific --------------------------------------------

	@GameTest
	public void moddedThrowablePaidByVanillaBehavesAsArtificeItem(GameTestHelper helper) {
		floor(helper);
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.DIRT, 3), 1, new ItemStack(DummyMod.PEBBLE));
			use(helper, owner);
			List<PebbleProjectile> pebbles = around(helper, owner, PebbleProjectile.class);
			check(helper, pebbles.size() == 1, "no modded projectile spawned");
			PebbleProjectile pebble = pebbles.getFirst();
			check(helper, showsItem(pebble, Items.DIRT), "the modded projectile does not render as dirt: " + syncedItems(pebble));
			hotbarIs(helper, owner, Items.DIRT, 2, "after the modded throw");
			artificeIntact(helper, vault, 1, DummyMod.PEBBLE);
			PebbleProjectile.lastHitItem = ItemStack.EMPTY;
			hitBlock(helper, pebble, new BlockPos(4, 0, 4));
			check(helper, PebbleProjectile.lastHitItem.is(DummyMod.PEBBLE), "the modded projectile's behaviour item was " + PebbleProjectile.lastHitItem);
			helper.assertBlockPresent(Blocks.GOLD_BLOCK, new BlockPos(4, 1, 4));
			helper.succeed();
		} finally {
			clear(helper, owner);
			cleanup(helper, owner);
		}
	}

	@GameTest(maxTicks = 100)
	public void moddedFoodPaidByVanillaAppliesItsEffect(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.DIRT, 2), 1, new ItemStack(DummyMod.TONIC));
			int drunk = TonicItem.drunk;
			use(helper, owner);
			check(helper, owner.isUsingItem(), "did not start drinking the modded tonic");
			ticks(owner, 20);
			check(helper, !owner.isUsingItem(), "drinking did not finish");
			check(helper, TonicItem.drunk == drunk + 1 && owner.hasEffect(MobEffects.GLOWING), "the modded tonic's effect was not applied");
			hotbarIs(helper, owner, Items.DIRT, 1, "after the tonic");
			artificeIntact(helper, vault, 1, DummyMod.TONIC);
			check(helper, owner.getInventory().countItem(DummyMod.TONIC) == 0, "tonic duplicated");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}
}

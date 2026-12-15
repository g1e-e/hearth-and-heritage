package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.world.entity.EntityType;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEgg;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.List;

import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.charge;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.cleanup;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.owner;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.setup;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.tridents;

/** Items whose use is checked again on later ticks or on release, used from an Artifice slot. */
public final class UseItemGameTests {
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

	private static void ticks(ServerPlayer player, int n) {
		for (int i = 0; i < n; i++) {
			player.doTick();
		}
	}

	private static void hotbarUnchanged(GameTestHelper helper, ServerPlayer owner) {
		check(helper, owner.getInventory().getSelectedItem().is(Items.STICK) && owner.getInventory().getSelectedItem().getCount() == 1, "hotbar item changed: " + owner.getInventory().getSelectedItem());
	}

	/** The single vanilla hotbar stick paid for a consuming Artifice action (and no stick appeared elsewhere). */
	static void stickPaid(GameTestHelper helper, ServerPlayer owner) {
		check(helper, owner.getInventory().getSelectedItem().isEmpty() && owner.getInventory().countItem(Items.STICK) == 0, "the vanilla stick did not pay: " + owner.getInventory().getSelectedItem());
	}

	/** Item stacks in an entity's synced data (what clients render it as). */
	static List<ItemStack> syncedItems(Entity entity) {
		List<ItemStack> out = new java.util.ArrayList<>();
		List<net.minecraft.network.syncher.SynchedEntityData.DataValue<?>> values = entity.getEntityData().getNonDefaultValues();
		if (values != null) {
			for (net.minecraft.network.syncher.SynchedEntityData.DataValue<?> value : values) {
				if (value.value() instanceof ItemStack stack) {
					out.add(stack);
				}
			}
		}
		return out;
	}

	static boolean showsItem(Entity entity, Item item) {
		return syncedItems(entity).stream().anyMatch(stack -> stack.is(item));
	}

	/** The vault slot still holds exactly one undamaged {@code item}. */
	static void artificeIntact(GameTestHelper helper, ArtificeVault vault, int slot, Item item) {
		check(helper, vault.get(slot).is(item) && vault.get(slot).getCount() == 1 && vault.get(slot).getDamageValue() == 0, "the Artifice " + item + " was used up or worn: " + vault.get(slot) + " dmg " + vault.get(slot).getDamageValue());
	}

	/** The real singleplayer bug: client and server player share an entity id; the use state must not be shared. */
	@GameTest
	public void tridentThrowSurvivesEntityWithSameId(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 2, new ItemStack(Items.TRIDENT));
			charge(helper, owner, 15);
			Zombie twin = EntityType.ZOMBIE.create(helper.getLevel(), EntitySpawnReason.TRIGGERED);
			check(helper, twin != null, "no zombie");
			twin.setId(owner.getId()); // equals()/hashCode() by id, like LocalPlayer vs ServerPlayer in singleplayer
			twin.stopUsingItem();
			owner.releaseUsingItem();
			check(helper, tridents(helper, owner).size() == 1, "no trident thrown after an equal-id entity stopped using");
			artificeIntact(helper, vault, 2, Items.TRIDENT);
			check(helper, owner.getInventory().countItem(Items.TRIDENT) == 0, "trident duplicated into the inventory");
			stickPaid(helper, owner);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	/** Same flow through the real packets the client sends. */
	@GameTest
	public void tridentThrowThroughPackets(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 2, new ItemStack(Items.TRIDENT));
			owner.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
			owner.connection.handleUseItem(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 1, owner.getYRot(), owner.getXRot()));
			check(helper, owner.isUsingItem(), "use packet did not start using the Artifice trident");
			ticks(owner, 15);
			check(helper, owner.isUsingItem(), "stopped mid-charge");
			owner.connection.handlePlayerAction(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
			check(helper, tridents(helper, owner).size() == 1, "release packet threw no trident");
			check(helper, showsItem(tridents(helper, owner).getFirst(), Items.STICK), "the thrown trident is not shown as the stick");
			artificeIntact(helper, vault, 2, Items.TRIDENT);
			check(helper, owner.getInventory().countItem(Items.TRIDENT) == 0, "trident duplicated into the inventory");
			stickPaid(helper, owner);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	private static ThrownTrident throwOne(GameTestHelper helper, ServerPlayer owner) {
		charge(helper, owner, 15);
		owner.releaseUsingItem();
		List<ThrownTrident> thrown = tridents(helper, owner);
		check(helper, thrown.size() == 1, "expected one thrown trident, got " + thrown.size());
		ThrownTrident trident = thrown.getFirst();
		trident.setNoPhysics(true); // what loyalty does when it flies back
		return trident;
	}

	@GameTest
	public void loyaltyTridentThrownAsStickReturnsTheStick(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 2, enchanted(helper, Items.TRIDENT, Enchantments.LOYALTY, 3));
			ThrownTrident trident = throwOne(helper, owner);
			stickPaid(helper, owner);
			check(helper, showsItem(trident, Items.STICK), "the Loyalty trident is not shown as the stick: " + syncedItems(trident));
			check(helper, trident.getWeaponItem().is(Items.TRIDENT), "the thrown trident's behaviour item is not the Artifice trident");
			artificeIntact(helper, vault, 2, Items.TRIDENT);
			trident.playerTouch(owner); // the Loyalty return arriving
			check(helper, trident.isRemoved(), "trident not picked up");
			check(helper, owner.getInventory().countItem(Items.STICK) == 1, "the Loyalty return did not give the stick back");
			check(helper, owner.getInventory().countItem(Items.TRIDENT) == 0, "the Loyalty return gave a trident");
			artificeIntact(helper, vault, 2, Items.TRIDENT);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}


	@GameTest
	public void plainTridentPickupGivesTheStick(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 3, new ItemStack(Items.TRIDENT));
			ThrownTrident trident = throwOne(helper, owner);
			stickPaid(helper, owner);
			trident.playerTouch(owner);
			check(helper, trident.isRemoved(), "trident not picked up");
			check(helper, owner.getInventory().countItem(Items.STICK) == 1 && owner.getInventory().countItem(Items.TRIDENT) == 0, "pickup should give the stick, not a trident");
			artificeIntact(helper, vault, 3, Items.TRIDENT);
			for (int i = 0; i < ArtificeVault.SIZE; i++) {
				check(helper, i == 3 || vault.get(i).isEmpty(), "pickup filled vault slot " + i);
			}
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void otherPlayerPickupNeverTouchesTheVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		ServerPlayer other = helper.makeMockServerPlayerInLevel();
		try {
			other.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 2, new ItemStack(Items.TRIDENT));
			ThrownTrident trident = throwOne(helper, owner);
			trident.setOwner(null); // anyone may pick it up
			trident.playerTouch(other);
			artificeIntact(helper, vault, 2, Items.TRIDENT);
			check(helper, other.getInventory().countItem(Items.STICK) == 1 && other.getInventory().countItem(Items.TRIDENT) == 0, "other player should get the stick that was thrown");
			helper.succeed();
		} finally {
			helper.getLevel().getServer().getPlayerList().remove(other);
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void riptideInWaterKeepsVaultTrident(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 2, enchanted(helper, Items.TRIDENT, Enchantments.RIPTIDE, 3));
			helper.getLevel().setBlock(owner.blockPosition(), Blocks.WATER.defaultBlockState(), 3);
			helper.getLevel().setBlock(owner.blockPosition().above(), Blocks.WATER.defaultBlockState(), 3);
			ticks(owner, 2);
			check(helper, owner.isInWaterOrRain(), "test setup: not in water");
			charge(helper, owner, 15);
			owner.releaseUsingItem();
			check(helper, owner.isAutoSpinAttack(), "riptide did not start");
			check(helper, tridents(helper, owner).isEmpty(), "riptide trident was thrown");
			artificeIntact(helper, vault, 2, Items.TRIDENT);
			check(helper, owner.getInventory().countItem(Items.TRIDENT) == 0, "trident duplicated");
			hotbarUnchanged(helper, owner);
			helper.succeed();
		} finally {
			helper.getLevel().setBlock(owner.blockPosition(), Blocks.AIR.defaultBlockState(), 3);
			helper.getLevel().setBlock(owner.blockPosition().above(), Blocks.AIR.defaultBlockState(), 3);
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void tridentMeleeUsesVaultTrident(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 2, enchanted(helper, Items.TRIDENT, Enchantments.IMPALING, 5));
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 1));
			float before = zombie.getHealth();
			ArtificeGameTests.fullyCharge(owner);
			owner.attack(zombie);
			float dealt = before - zombie.getHealth();
			check(helper, dealt >= 8.5F, "trident melee did not use the vault trident (dealt " + dealt + ")");
			artificeIntact(helper, vault, 2, Items.TRIDENT);
			hotbarUnchanged(helper, owner);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void bowFiresFromVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			// The ammo is the selected vanilla hotbar item (arrows here); arrows elsewhere are not used.
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.ARROW, 16), 1, new ItemStack(Items.BOW));
			owner.getInventory().setItem(5, new ItemStack(Items.ARROW, 16));
			charge(helper, owner, 20);
			owner.releaseUsingItem();
			check(helper, around(helper, owner, Arrow.class).size() == 1, "bow fired no arrow");
			check(helper, owner.getInventory().getSelectedItem().getCount() == 15 && owner.getInventory().getItem(5).getCount() == 16, "the hotbar arrow did not pay (hotbar " + owner.getInventory().getSelectedItem() + ", slot 5 " + owner.getInventory().getItem(5) + ")");
			artificeIntact(helper, vault, 1, Items.BOW);
			check(helper, owner.getInventory().countItem(Items.BOW) == 0, "bow duplicated");
			helper.succeed();
		} finally {
			around(helper, owner, Arrow.class).forEach(Entity::discard);
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void crossbowLoadsAndFiresFromVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.ARROW, 16), 1, new ItemStack(Items.CROSSBOW));
			charge(helper, owner, 30);
			owner.releaseUsingItem();
			check(helper, CrossbowItem.isCharged(vault.get(1)), "crossbow in the vault is not loaded: " + vault.get(1));
			check(helper, owner.getInventory().countItem(Items.ARROW) == 15, "arrow not loaded from the hotbar");
			use(helper, owner);
			check(helper, around(helper, owner, Arrow.class).size() == 1, "loaded crossbow fired no arrow");
			check(helper, !CrossbowItem.isCharged(vault.get(1)) && vault.get(1).getDamageValue() == 0, "vault crossbow still loaded or worn: " + vault.get(1));
			check(helper, owner.getInventory().countItem(Items.CROSSBOW) == 0, "crossbow duplicated");
			helper.succeed();
		} finally {
			around(helper, owner, Arrow.class).forEach(Entity::discard);
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void fishingRodBobberStaysAndReelsIn(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 0, new ItemStack(Items.FISHING_ROD));
			use(helper, owner);
			FishingHook hook = owner.fishing;
			check(helper, hook != null, "rod did not cast");
			for (int i = 0; i < 5; i++) {
				hook.tick();
				owner.doTick();
			}
			check(helper, !hook.isRemoved() && owner.fishing == hook, "bobber was removed while the rod is the Artifice item");
			hook.setOnGround(true); // reeling in from the ground costs 2 durability
			use(helper, owner);
			check(helper, owner.fishing == null && hook.isRemoved(), "rod did not reel in");
			artificeIntact(helper, vault, 0, Items.FISHING_ROD);
			hotbarUnchanged(helper, owner);

			// Switching Artifice off: the hotbar stick is held, so the bobber goes away.
			use(helper, owner);
			FishingHook again = owner.fishing;
			check(helper, again != null, "rod did not cast again");
			ArtificeServer.toggleForTest(owner, false);
			again.tick();
			check(helper, again.isRemoved(), "bobber survived after the rod stopped being held");
			helper.succeed();
		} finally {
			around(helper, owner, FishingHook.class).forEach(Entity::discard);
			cleanup(helper, owner);
		}
	}

	private static void throwable(GameTestHelper helper, Item item, ItemStack stack, Class<? extends Entity> projectile, boolean cooldown) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 1, stack);
			use(helper, owner);
			List<? extends Entity> thrown = around(helper, owner, projectile);
			check(helper, thrown.size() == 1, item + ": no " + projectile.getSimpleName() + " spawned");
			check(helper, ItemStack.matches(vault.get(1), stack), item + ": the Artifice stack changed: " + vault.get(1));
			check(helper, owner.getInventory().countItem(item) == 0, item + ": duplicated into the inventory");
			if (thrown.getFirst() instanceof net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile itemProjectile) {
				check(helper, showsItem(itemProjectile, Items.STICK), item + ": not shown as the stick: " + syncedItems(itemProjectile));
				check(helper, itemProjectile.getItem().is(item), item + ": behaviour item is not the Artifice item: " + itemProjectile.getItem());
			}
			if (cooldown) {
				check(helper, owner.getCooldowns().isOnCooldown(vault.get(1)), item + ": no cooldown");
			}
			stickPaid(helper, owner);
			helper.succeed();
		} finally {
			around(helper, owner, projectile).forEach(Entity::discard);
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void snowballFromVault(GameTestHelper helper) {
		throwable(helper, Items.SNOWBALL, new ItemStack(Items.SNOWBALL), Snowball.class, false);
	}

	@GameTest
	public void eggFromVault(GameTestHelper helper) {
		throwable(helper, Items.EGG, new ItemStack(Items.EGG), ThrownEgg.class, false);
	}

	@GameTest
	public void enderPearlFromVault(GameTestHelper helper) {
		throwable(helper, Items.ENDER_PEARL, new ItemStack(Items.ENDER_PEARL), ThrownEnderpearl.class, true);
	}

	@GameTest
	public void windChargeFromVault(GameTestHelper helper) {
		throwable(helper, Items.WIND_CHARGE, new ItemStack(Items.WIND_CHARGE), WindCharge.class, true);
	}

	@GameTest
	public void splashPotionFromVault(GameTestHelper helper) {
		ItemStack potion = PotionContents.createItemStack(Items.SPLASH_POTION, Potions.WATER);
		throwable(helper, Items.SPLASH_POTION, potion, ThrownSplashPotion.class, false);
	}

	@GameTest
	public void eatingFromVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 1, new ItemStack(Items.BREAD));
			owner.getFoodData().setFoodLevel(4);
			use(helper, owner);
			check(helper, owner.isUsingItem(), "did not start eating");
			ticks(owner, 40);
			check(helper, !owner.isUsingItem(), "eating never finished");
			artificeIntact(helper, vault, 1, Items.BREAD);
			check(helper, owner.getFoodData().getFoodLevel() > 4, "no food gained");
			stickPaid(helper, owner);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void drinkingKeepsArtificePotionAndLeavesNoBottle(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 1, PotionContents.createItemStack(Items.POTION, Potions.WATER));
			use(helper, owner);
			check(helper, owner.isUsingItem(), "did not start drinking");
			ticks(owner, 40);
			check(helper, !owner.isUsingItem(), "drinking never finished");
			check(helper, vault.get(1).is(Items.POTION) && vault.get(1).getCount() == 1, "the Artifice potion was used up: " + vault.get(1));
			check(helper, owner.getInventory().countItem(Items.GLASS_BOTTLE) == 0 && owner.getInventory().countItem(Items.POTION) == 0, "bottle/potion landed in the inventory");
			stickPaid(helper, owner);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void shieldBlocksFromVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			setup(helper, owner, new ItemStack(Items.STICK), 1, new ItemStack(Items.SHIELD));
			use(helper, owner);
			ticks(owner, 10);
			check(helper, owner.isUsingItem() && owner.isBlocking(), "not blocking with the Artifice shield");
			hotbarUnchanged(helper, owner);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void spyglassScopesFromVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			setup(helper, owner, new ItemStack(Items.STICK), 1, new ItemStack(Items.SPYGLASS));
			use(helper, owner);
			ticks(owner, 10);
			check(helper, owner.isUsingItem() && owner.isScoping(), "not scoping with the Artifice spyglass");
			owner.releaseUsingItem();
			check(helper, !owner.isUsingItem(), "spyglass release did not stop");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void goatHornFromVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 1, new ItemStack(Items.GOAT_HORN));
			use(helper, owner);
			check(helper, owner.isUsingItem() && owner.getCooldowns().isOnCooldown(vault.get(1)), "goat horn not played from the vault");
			ticks(owner, 10);
			check(helper, owner.isUsingItem(), "goat horn use stopped early");
			hotbarUnchanged(helper, owner);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void spearChargeFromVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = setup(helper, owner, new ItemStack(Items.STICK), 1, new ItemStack(Items.IRON_SPEAR));
			use(helper, owner);
			check(helper, owner.isUsingItem(), "spear charge did not start");
			ticks(owner, 10);
			check(helper, owner.isUsingItem(), "spear charge stopped early");
			owner.releaseUsingItem();
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 1));
			float before = zombie.getHealth();
			ArtificeGameTests.fullyCharge(owner);
			owner.attack(zombie);
			check(helper, before - zombie.getHealth() > 1.5F, "spear melee did not use the vault spear");
			check(helper, vault.get(1).is(Items.IRON_SPEAR) && vault.get(1).getDamageValue() == 0, "the Artifice spear lost durability");
			check(helper, owner.getInventory().countItem(Items.IRON_SPEAR) == 0, "spear duplicated");
			hotbarUnchanged(helper, owner);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}
}

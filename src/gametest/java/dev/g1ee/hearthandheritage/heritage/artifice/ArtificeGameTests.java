package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.world.entity.EntityType;
import dev.g1ee.hhtest.fakedisarm.FakeDisarmMod;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.Set;

/**
 * Artifice GameTests. Runs on a GameTest server: {@code ./gradlew runGameTest}.
 * In the same package as the Artifice internals so it can use the package-private test hooks.
 */
public final class ArtificeGameTests {
	// --- helpers -------------------------------------------------------------------------------

	private static void check(GameTestHelper helper, boolean condition, String message) {
		if (!condition) {
			throw helper.assertionException(Component.literal(message));
		}
	}

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		Vec3 pos = helper.absoluteVec(new Vec3(1.5, 1.0, 1.5));
		player.teleportTo(pos.x, pos.y, pos.z);
		player.setGameMode(GameType.SURVIVAL);
		return player;
	}

	private static ServerPlayer owner(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		ArtificeTestHooks.grantForTest(player);
		return player;
	}

	private static void cleanup(GameTestHelper helper, ServerPlayer... players) {
		for (ServerPlayer player : players) {
			FakeDisarmMod.disarm(player);
			ArtificeTestHooks.revokeTestOwner(player);
			helper.getLevel().getServer().getPlayerList().remove(player);
		}
	}

	private static ArtificeVault vault(GameTestHelper helper, ServerPlayer player) {
		ArtificeVault vault = ArtificeServer.vault(player);
		check(helper, vault != null, "owner has no Artifice vault");
		return vault;
	}

	/** Hotbar: a stick (selected). Artifice: sword, pickaxe, bread, cobblestone, bow (one each); Artifice on, slot 0. */
	private static ArtificeVault loadout(GameTestHelper helper, ServerPlayer player) {
		player.getInventory().setSelectedSlot(0);
		player.getInventory().setItem(0, new ItemStack(Items.STICK));
		ArtificeVault vault = vault(helper, player);
		vault.set(0, new ItemStack(Items.DIAMOND_SWORD));
		vault.set(1, new ItemStack(Items.IRON_PICKAXE));
		vault.set(2, new ItemStack(Items.BREAD));
		vault.set(3, new ItemStack(Items.COBBLESTONE));
		vault.set(4, new ItemStack(Items.BOW));
		ArtificeServer.toggleForTest(player, true);
		ArtificeServer.selectForTest(player, 0);
		return vault;
	}

	private static void assertLoadoutIntact(GameTestHelper helper, ArtificeVault vault, String when) {
		check(helper, vault.get(0).is(Items.DIAMOND_SWORD) && vault.get(0).getCount() == 1, "sword lost " + when);
		check(helper, vault.get(1).is(Items.IRON_PICKAXE), "pickaxe lost " + when);
		check(helper, vault.get(2).is(Items.BREAD) && vault.get(2).getCount() == 1, "bread changed " + when);
		check(helper, vault.get(3).is(Items.COBBLESTONE) && vault.get(3).getCount() == 1, "cobblestone changed " + when);
		check(helper, vault.get(4).is(Items.BOW), "bow lost " + when);
	}

	static void fullyCharge(ServerPlayer player) {
		try {
			Field field = LivingEntity.class.getDeclaredField("attackStrengthTicker");
			field.setAccessible(true);
			field.setInt(player, 1000);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	private static void command(GameTestHelper helper, String command) {
		MinecraftServer server = helper.getLevel().getServer();
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
	}

	// --- ownership / access -------------------------------------------------------------------

	@GameTest
	public void nonOwnerHasNoAccess(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		ServerPlayer other = player(helper);
		try {
			loadout(helper, owner);
			check(helper, ArtificeServer.vault(other) == null, "non-owner got a vault");
			check(helper, !ArtificeOwnership.isOwner(other), "non-owner is owner");
			// Forged packets from the non-owner are rejected.
			ArtificeServer.toggleForTest(other, true);
			ArtificeServer.selectForTest(other, 3);
			check(helper, ArtificeServer.vault(other) == null && !Artifice.isActive(other), "non-owner toggle took effect");
			// Non-owner's own Artifice menu slots are inactive, empty and locked.
			for (int i = 0; i < ArtificeSlot.COUNT; i++) {
				Slot slot = other.inventoryMenu.getSlot(InventoryMenu.SHIELD_SLOT + 1 + i);
				check(helper, slot instanceof ArtificeSlot, "missing Artifice slot");
				check(helper, !slot.isActive() && slot.getItem().isEmpty() && !slot.mayPickup(other) && !slot.mayPlace(new ItemStack(Items.DIRT)), "non-owner slot usable");
				slot.set(new ItemStack(Items.DIAMOND));
				check(helper, slot.getItem().isEmpty(), "non-owner slot accepted an item");
			}
			// Out-of-range selection from the owner is rejected.
			ArtificeServer.selectForTest(owner, 7);
			ArtificeServer.selectForTest(owner, -1);
			check(helper, vault(helper, owner).selected == 0, "out-of-range selection accepted");
			// The owner's slots, touched from outside the owner's own click: copies only, writes ignored.
			Slot ownerSlot = owner.inventoryMenu.getSlot(InventoryMenu.SHIELD_SLOT + 1);
			ownerSlot.getItem().setCount(0);
			ownerSlot.set(ItemStack.EMPTY);
			ownerSlot.remove(64);
			assertLoadoutIntact(helper, vault(helper, owner), "after outside slot access");
			helper.succeed();
		} finally {
			cleanup(helper, owner, other);
		}
	}

	@GameTest
	public void ownerMenuClickMovesItems(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = vault(helper, owner);
			owner.getInventory().setItem(9, new ItemStack(Items.GOLDEN_AXE));
			int invSlot = 9; // InventoryMenu index 9 = inventory slot 9
			int artificeSlot = InventoryMenu.SHIELD_SLOT + 1 + 2;
			// pick up the axe, put it into Artifice slot 2
			owner.inventoryMenu.clicked(invSlot, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, owner);
			owner.inventoryMenu.clicked(artificeSlot, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, owner);
			check(helper, vault.get(2).is(Items.GOLDEN_AXE), "click did not move the axe into Artifice");
			check(helper, owner.getInventory().getItem(9).isEmpty() && owner.inventoryMenu.getCarried().isEmpty(), "axe duplicated");
			// plain click picks it up onto the cursor, and a second click puts it down in the inventory
			owner.inventoryMenu.clicked(artificeSlot, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, owner);
			check(helper, vault.get(2).isEmpty() && owner.inventoryMenu.getCarried().is(Items.GOLDEN_AXE), "pickup click did not lift the axe out of Artifice");
			owner.inventoryMenu.clicked(artificeSlot, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, owner);
			check(helper, vault.get(2).is(Items.GOLDEN_AXE), "put-back click failed");
			// shift-click it back out
			owner.inventoryMenu.clicked(artificeSlot, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, owner);
			check(helper, vault.get(2).isEmpty(), "shift-click did not take the axe out");
			check(helper, owner.getInventory().contains(new ItemStack(Items.GOLDEN_AXE)), "axe vanished");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	// --- persistence --------------------------------------------------------------------------

	@GameTest(maxTicks = 100)
	public void survivesDeathAndRespawn(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		ServerPlayer respawned = owner;
		try {
			loadout(helper, owner);
			check(helper, !helper.getLevel().getGameRules().get(net.minecraft.world.level.gamerules.GameRules.KEEP_INVENTORY), "keepInventory is on");
			owner.die(helper.getLevel().damageSources().genericKill());
			respawned = helper.getLevel().getServer().getPlayerList().respawn(owner, false, Entity.RemovalReason.KILLED);
			ArtificeVault vault = vault(helper, respawned);
			assertLoadoutIntact(helper, vault, "after death + respawn");
			check(helper, respawned.getInventory().isEmpty(), "inventory was kept (keepInventory?)");
			helper.succeed();
		} finally {
			cleanup(helper, respawned);
			ArtificeTestHooks.revokeTestOwner(owner);
		}
	}

	@GameTest
	public void survivesDimensionChange(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
			check(helper, nether != null, "no nether");
			owner.teleportTo(nether, 0.5, 100, 0.5, Set.of(), 0, 0, true);
			assertLoadoutIntact(helper, vault(helper, owner), "in the nether");
			Vec3 back = helper.absoluteVec(new Vec3(1.5, 1.0, 1.5));
			owner.teleportTo(helper.getLevel(), back.x, back.y, back.z, Set.of(), 0, 0, true);
			check(helper, vault(helper, owner) == vault, "vault replaced");
			assertLoadoutIntact(helper, vault, "after returning");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void commandsDoNotTouchArtifice(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			String target = owner.getStringUUID();
			command(helper, "clear " + target);
			for (String slot : new String[]{"weapon.mainhand", "weapon.offhand", "hotbar.0", "armor.head", "player.cursor", "container.0"}) {
				command(helper, "item replace entity " + target + " " + slot + " with minecraft:air");
			}
			check(helper, owner.getInventory().getSelectedItem().isEmpty(), "/clear did not clear the hotbar");
			assertLoadoutIntact(helper, vault, "after /clear and /item replace");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	// --- disarm immunity ----------------------------------------------------------------------

	@GameTest
	public void directDisarmsOnlyTakeTheHotbarItem(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			owner.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
			owner.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
			check(helper, owner.getInventory().getSelectedItem().isEmpty(), "setItemInHand did not clear the real hand");
			owner.getInventory().setItem(0, new ItemStack(Items.STICK));
			owner.getInventory().removeItem(owner.getInventory().getSelectedItem());
			owner.getInventory().setItem(0, new ItemStack(Items.STICK));
			owner.drop(true);
			check(helper, owner.getInventory().getSelectedItem().isEmpty(), "drop did not drop the hotbar item");
			owner.getInventory().setItem(0, new ItemStack(Items.STICK));
			owner.getInventory().clearContent();
			owner.getInventory().dropAll();
			assertLoadoutIntact(helper, vault, "after direct disarms");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void fakeDisarmModCannotReachArtifice(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			FakeDisarmMod.stripEverything(owner);
			assertLoadoutIntact(helper, vault, "after the fake mod stripped every inventory/storage");
			check(helper, owner.getInventory().isEmpty(), "fake mod failed to strip the normal inventory");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	// --- actions ------------------------------------------------------------------------------

	@GameTest
	public void attackUsesArtificeWeapon(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			ItemStack stick = owner.getInventory().getSelectedItem();
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 1));
			float before = zombie.getHealth();
			fullyCharge(owner);
			owner.attack(zombie);
			float dealt = before - zombie.getHealth();
			check(helper, dealt >= 6.5F, "attack did not use the diamond sword (dealt " + dealt + ")");
			check(helper, vault.get(0).getDamageValue() == 0, "an Artifice sword lost durability: " + vault.get(0).getDamageValue());
			check(helper, owner.getInventory().getSelectedItem() == stick && stick.is(Items.STICK) && stick.getCount() == 1, "hotbar item changed");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void disarmDuringAttackOnlyTakesHotbarItem(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 1));
			float before = zombie.getHealth();
			FakeDisarmMod.SEEN_MAIN_HAND.clear();
			FakeDisarmMod.arm(owner);
			fullyCharge(owner);
			owner.attack(zombie);
			FakeDisarmMod.disarm(owner);
			check(helper, before - zombie.getHealth() >= 6.5F, "attack did not use the sword");
			check(helper, !FakeDisarmMod.SEEN_MAIN_HAND.isEmpty(), "disarm events did not fire");
			// Fabric event listeners see the logical (Artifice) item as a read-only view (t712u) ...
			check(helper, FakeDisarmMod.SEEN_MAIN_HAND.stream().anyMatch(seen -> seen.is(Items.DIAMOND_SWORD)), "event listeners did not see the Artifice sword: " + FakeDisarmMod.SEEN_MAIN_HAND);
			// ... but nothing they did with it took or copied it.
			check(helper, owner.getInventory().countItem(Items.DIAMOND_SWORD) == 0, "a copy of the Artifice sword entered the inventory");
			check(helper, helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(owner.blockPosition()).inflate(32), e -> e.getItem().is(Items.DIAMOND_SWORD)).isEmpty(), "a copy of the Artifice sword was dropped");
			check(helper, vault.get(0).is(Items.DIAMOND_SWORD) && vault.get(0).getCount() == 1 && vault.get(0).getDamageValue() == 0, "sword lost/changed during the attack: " + vault.get(0));
			check(helper, owner.getInventory().getSelectedItem().isEmpty(), "the disarm should still take the hotbar item");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void miningUsesArtificeTool(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			ArtificeServer.selectForTest(owner, 1);
			owner.getInventory().setItem(0, new ItemStack(Items.DIRT, 5));
			ItemStack dirt = owner.getInventory().getSelectedItem();
			BlockPos rel = new BlockPos(1, 2, 2);
			helper.setBlock(rel, Blocks.STONE);
			check(helper, owner.hasCorrectToolForDrops(Blocks.STONE.defaultBlockState()), "pickaxe not used for the drop check");
			check(helper, owner.getDestroySpeed(Blocks.STONE.defaultBlockState()) > 1.0F, "pickaxe not used for mining speed");
			FakeDisarmMod.arm(owner);
			boolean broken = owner.gameMode.destroyBlock(helper.absolutePos(rel));
			FakeDisarmMod.disarm(owner);
			check(helper, broken && helper.getBlockState(rel).isAir(), "block not broken");
			helper.assertItemEntityPresent(Items.COBBLESTONE);
			check(helper, vault.get(1).is(Items.IRON_PICKAXE) && vault.get(1).getDamageValue() == 0, "an Artifice pickaxe lost durability: " + vault.get(1));
			check(helper, owner.getInventory().getSelectedItem().isEmpty() || owner.getInventory().getSelectedItem() == dirt, "hotbar item replaced");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void placingUsesArtificeBlocks(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			ArtificeServer.selectForTest(owner, 3);
			ItemStack stick = owner.getInventory().getSelectedItem();
			BlockPos floor = new BlockPos(2, 1, 2);
			helper.setBlock(floor, Blocks.STONE);
			BlockPos abs = helper.absolutePos(floor);
			BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(abs).add(0, 0.5, 0), Direction.UP, abs, false);
			FakeDisarmMod.arm(owner);
			InteractionResult result = owner.gameMode.useItemOn(owner, helper.getLevel(), owner.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND, hit);
			FakeDisarmMod.disarm(owner);
			check(helper, result.consumesAction(), "placing failed: " + result);
			helper.assertBlockPresent(Blocks.COBBLESTONE, floor.above());
			check(helper, vault.get(3).is(Items.COBBLESTONE) && vault.get(3).getCount() == 1, "placement used up the Artifice cobblestone: " + vault.get(3));
			check(helper, vault.get(0).is(Items.DIAMOND_SWORD), "sword lost");
			check(helper, owner.getInventory().getSelectedItem().isEmpty() || owner.getInventory().getSelectedItem() == stick, "hotbar item replaced");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest(maxTicks = 100)
	public void eatingUsesArtificeFood(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			ArtificeServer.selectForTest(owner, 2);
			owner.getFoodData().setFoodLevel(4);
			ItemStack stick = owner.getInventory().getSelectedItem();
			owner.gameMode.useItem(owner, helper.getLevel(), owner.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND);
			check(helper, owner.isUsingItem(), "did not start eating the Artifice bread");
			check(helper, !owner.getUseItem().isEmpty() && owner.getUseItem().is(Items.BREAD), "use item is not bread");
			owner.getUseItem().setCount(0); // a disarm on the in-use stack only gets a copy
			for (int i = 0; i < 40 && owner.isUsingItem(); i++) {
				owner.doTick();
			}
			check(helper, !owner.isUsingItem(), "eating did not finish");
			check(helper, owner.getFoodData().getFoodLevel() > 4, "bread was not eaten");
			check(helper, vault.get(2).is(Items.BREAD) && vault.get(2).getCount() == 1, "the Artifice bread was used up: " + vault.get(2));
			check(helper, vault.get(0).is(Items.DIAMOND_SWORD), "sword lost");
			check(helper, stick.isEmpty() && owner.getInventory().getSelectedItem().isEmpty(), "the vanilla stick did not pay for the bread: " + owner.getInventory().getSelectedItem());
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void offWhenToggledOff(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			ArtificeServer.toggleForTest(owner, false);
			Zombie zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 1, 1));
			float before = zombie.getHealth();
			fullyCharge(owner);
			owner.attack(zombie);
			check(helper, before - zombie.getHealth() < 3.0F, "Artifice sword used while Artifice is off");
			check(helper, vault.get(0).getDamageValue() == 0, "sword damaged while off");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}
}

package dev.g1ee.hearthandheritage.heritage.artifice;

import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.Optional;

import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.cleanup;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.owner;
import static dev.g1ee.hearthandheritage.heritage.artifice.TridentGameTests.setup;

/**
 * Vault repair and stack size (TIN-8 reworked for TIN-9): damaged items in a vault regain 1
 * durability per tick, each point paid with 1 XP point (free with infinite materials); a vault slot
 * holds one item, and bigger stacks from older saves keep one and relocate the rest.
 */
public final class BigStackRegenGameTests {
	/** Menu index of Artifice slot 0 in the player's InventoryMenu. */
	private static final int MENU_SLOT = InventoryMenu.SHIELD_SLOT + 1;

	private static void check(GameTestHelper helper, boolean condition, String message) {
		if (!condition) {
			throw helper.assertionException(Component.literal(message));
		}
	}

	private static ItemStack damaged(Item item, int damage) {
		ItemStack stack = new ItemStack(item);
		stack.setDamageValue(damage);
		return stack;
	}

	/** Artifice set up with only {@code stack} in {@code slot}; hotbar holds a stick. */
	private static ArtificeVault vaultWith(GameTestHelper helper, ServerPlayer owner, int slot, ItemStack stack) {
		return setup(helper, owner, new ItemStack(Items.STICK), slot, stack);
	}

	/** Level and bar must be exactly what vanilla gives a fresh player for {@code points} points. */
	private static void xpIs(GameTestHelper helper, ServerPlayer player, int points, String when) {
		ServerPlayer reference = owner(helper);
		try {
			reference.giveExperiencePoints(points);
			check(helper, player.totalExperience == points, when + ": total XP " + player.totalExperience + ", expected " + points);
			check(helper, player.experienceLevel == reference.experienceLevel && Math.abs(player.experienceProgress - reference.experienceProgress) < 1.0E-3F,
					when + ": level/bar " + player.experienceLevel + "/" + player.experienceProgress + ", expected " + reference.experienceLevel + "/" + reference.experienceProgress);
		} finally {
			cleanup(helper, reference);
		}
	}

	private static int everywhere(GameTestHelper helper, ServerPlayer player, ArtificeVault vault, Item item) {
		int total = player.getInventory().countItem(item);
		for (int i = 0; i < ArtificeVault.SIZE; i++) {
			total += vault.get(i).is(item) ? vault.get(i).getCount() : 0;
		}
		for (ItemEntity entity : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(player.blockPosition()).inflate(16))) {
			total += entity.getItem().is(item) ? entity.getItem().getCount() : 0;
		}
		return total;
	}

	private static Tag stacksTag(GameTestHelper helper, List<ItemStack> stacks, int selected) {
		RegistryOps<Tag> ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
		CompoundTag tag = new CompoundTag();
		net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
		for (ItemStack stack : stacks) {
			list.add(ArtificeVault.BIG_STACK_CODEC.encodeStart(ops, stack).getOrThrow());
		}
		tag.put("stacks", list);
		tag.putInt("selected", selected);
		return tag;
	}

	private static ArtificeVault parse(GameTestHelper helper, Tag tag) {
		RegistryOps<Tag> ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
		return ArtificeVault.CODEC.parse(ops, tag).getOrThrow();
	}

	// --- XP repair ------------------------------------------------------------------------------

	@GameTest
	public void xpRepairOnePointPerTickCostsOneXpPoint(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			check(helper, ArtificeVault.REGEN_PER_TICK == 1, "repair rate is not 1 per tick");
			ArtificeVault vault = vaultWith(helper, owner, 1, damaged(Items.DIAMOND_SWORD, 100));
			vault.set(3, damaged(Items.IRON_PICKAXE, 2));
			owner.giveExperiencePoints(100);
			for (int i = 0; i < 5; i++) {
				ArtificeServer.regenTick(owner);
			}
			check(helper, vault.get(1).getDamageValue() == 95, "sword damage after 5 ticks: " + vault.get(1).getDamageValue());
			check(helper, vault.get(3).getDamageValue() == 0, "pickaxe did not stop at 0: " + vault.get(3).getDamageValue());
			check(helper, vault.get(1).getCount() == 1 && vault.get(3).getCount() == 1, "repair changed counts");
			xpIs(helper, owner, 100 - 5 - 2, "after 7 repaired points");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void noRepairWithoutXp(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = vaultWith(helper, owner, 0, damaged(Items.DIAMOND_SWORD, 40));
			check(helper, owner.totalExperience == 0 && owner.experienceLevel == 0, "test setup: player has XP");
			for (int i = 0; i < 10; i++) {
				ArtificeServer.regenTick(owner);
			}
			check(helper, vault.get(0).getDamageValue() == 40, "repaired without XP: " + vault.get(0).getDamageValue());
			check(helper, !vault.regenPending, "repair reported a change without XP");
			owner.giveExperiencePoints(3);
			for (int i = 0; i < 10; i++) {
				ArtificeServer.regenTick(owner);
			}
			check(helper, vault.get(0).getDamageValue() == 37, "3 XP points should repair exactly 3: " + vault.get(0).getDamageValue());
			xpIs(helper, owner, 0, "after spending all XP");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void creativeRepairsFree(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = vaultWith(helper, owner, 0, damaged(Items.DIAMOND_SWORD, 40));
			owner.setGameMode(GameType.CREATIVE);
			owner.giveExperiencePoints(5);
			for (int i = 0; i < 10; i++) {
				ArtificeServer.regenTick(owner);
			}
			check(helper, vault.get(0).getDamageValue() == 30, "creative repair: " + vault.get(0).getDamageValue());
			check(helper, owner.totalExperience == 5, "creative repair spent XP: " + owner.totalExperience);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void repairRunsWhileArtificeOff(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = vaultWith(helper, owner, 2, damaged(Items.BOW, 30));
			owner.giveExperiencePoints(50);
			ArtificeServer.toggleForTest(owner, false);
			check(helper, !vault.active, "Artifice still on");
			for (int i = 0; i < 10; i++) {
				ArtificeServer.regenTick(owner);
			}
			check(helper, vault.get(2).getDamageValue() == 20, "bow did not repair while Artifice was off: " + vault.get(2).getDamageValue());
			check(helper, owner.totalExperience == 40, "XP spent: " + owner.totalExperience);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void unbreakableAndNonDamageableUnaffected(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ItemStack unbreakable = damaged(Items.NETHERITE_SWORD, 50);
			unbreakable.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
			ArtificeVault vault = vaultWith(helper, owner, 0, unbreakable);
			vault.set(1, new ItemStack(Items.COBBLESTONE));
			owner.giveExperiencePoints(20);
			ItemStack beforeUnbreakable = vault.get(0).copy();
			for (int i = 0; i < 10; i++) {
				ArtificeServer.regenTick(owner);
			}
			check(helper, ItemStack.matches(beforeUnbreakable, vault.get(0)), "Unbreakable item changed: " + vault.get(0));
			check(helper, vault.get(1).is(Items.COBBLESTONE) && vault.get(1).getCount() == 1, "non-damageable stack changed: " + vault.get(1));
			check(helper, !vault.regenPending, "repair reported a change with nothing to repair");
			check(helper, owner.totalExperience == 20, "XP spent with nothing to repair: " + owner.totalExperience);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void operatorVaultRepairs(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		ServerPlayer operator = owner(helper);
		try {
			ArtificeTestHooks.revokeTestOwner(operator);
			MinecraftServer server = helper.getLevel().getServer();
			server.getPlayerList().op(operator.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
			HeritageServer.chooseForTest(operator, Heritages.ARTIFICE.id());
			ArtificeVault opVault = ArtificeServer.vault(operator);
			ArtificeVault ownerVault = vaultWith(helper, owner, 0, damaged(Items.DIAMOND_AXE, 40));
			check(helper, opVault != null && opVault != ownerVault, "operator has no separate vault");
			opVault.set(4, damaged(Items.DIAMOND_SHOVEL, 7));
			owner.giveExperiencePoints(30);
			operator.giveExperiencePoints(30);
			for (int i = 0; i < 4; i++) {
				ArtificeServer.regenTick(operator);
				ArtificeServer.regenTick(owner);
			}
			check(helper, opVault.get(4).getDamageValue() == 3, "operator vault repair: " + opVault.get(4).getDamageValue());
			check(helper, ownerVault.get(0).getDamageValue() == 36, "owner vault repair: " + ownerVault.get(0).getDamageValue());
			check(helper, owner.totalExperience == 26 && operator.totalExperience == 26, "XP not charged per player: " + owner.totalExperience + "/" + operator.totalExperience);
			// The operator's stored vault keeps repairing after the operator leaves Artifice.
			HeritageServer.chooseForTest(operator, null);
			check(helper, ArtificeServer.vault(operator) == null, "operator kept access after leaving Artifice");
			ArtificeServer.regenTick(operator);
			check(helper, opVault.get(4).getDamageValue() == 2, "stored operator vault stopped repairing: " + opVault.get(4).getDamageValue());
			server.getPlayerList().deop(operator.nameAndId());
			helper.succeed();
		} finally {
			cleanup(helper, operator);
			cleanup(helper, owner);
		}
	}

	/** Repair during a use (shield, bow) keeps the use going and the stop-using write-back carries it; no dupes. */
	@GameTest
	public void repairDuringUseKeepsUseAndWriteBack(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = vaultWith(helper, owner, 1, damaged(Items.SHIELD, 100));
			owner.giveExperiencePoints(1000);
			owner.gameMode.useItem(owner, helper.getLevel(), owner.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND);
			check(helper, owner.isUsingItem(), "shield not raised");
			for (int i = 0; i < 10; i++) {
				owner.doTick();
				ArtificeServer.regenTick(owner);
			}
			check(helper, owner.isUsingItem() && owner.isBlocking(), "repair interrupted the use");
			check(helper, vault.get(1).getDamageValue() == 90, "live shield damage during use: " + vault.get(1).getDamageValue());
			owner.stopUsingItem();
			check(helper, vault.get(1).is(Items.SHIELD) && vault.get(1).getDamageValue() == 90, "write-back lost or undid the repair: " + vault.get(1));
			check(helper, owner.getInventory().countItem(Items.SHIELD) == 0, "shield duplicated");
			// Bow: draw with repair ticking; the shot itself costs no durability; the hotbar arrow is the ammo.
			vault.set(2, damaged(Items.BOW, 50));
			owner.getInventory().setItem(0, new ItemStack(Items.ARROW, 4));
			ArtificeServer.selectForTest(owner, 2);
			owner.gameMode.useItem(owner, helper.getLevel(), owner.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND);
			for (int i = 0; i < 20; i++) {
				owner.doTick();
				ArtificeServer.regenTick(owner);
			}
			check(helper, owner.isUsingItem(), "repair interrupted the bow draw");
			owner.releaseUsingItem();
			check(helper, owner.getInventory().countItem(Items.ARROW) == 3, "bow did not fire after repair ticks");
			check(helper, vault.get(2).is(Items.BOW) && vault.get(2).getDamageValue() == 30, "bow damage (50 - 20 repaired, shot is free): " + vault.get(2).getDamageValue());
			helper.succeed();
		} finally {
			helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.projectile.arrow.Arrow.class, new AABB(owner.blockPosition()).inflate(64)).forEach(net.minecraft.world.entity.Entity::discard);
			cleanup(helper, owner);
		}
	}

	// --- one item per slot ------------------------------------------------------------------------

	@GameTest
	public void vaultHoldsOneItemPerSlot(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			check(helper, ArtificeVault.MAX_STACK == 1, "MAX_STACK is not 1");
			check(helper, ArtificeVault.maxStack(new ItemStack(Items.COBBLESTONE)) == 1, "64-stack item limit");
			check(helper, ArtificeVault.maxStack(new ItemStack(Items.ENDER_PEARL)) == 1, "16-stack item limit");
			check(helper, ArtificeVault.maxStack(new ItemStack(Items.DIAMOND_SWORD)) == 1, "sword limit");
			ArtificeVault vault = vaultWith(helper, owner, 0, new ItemStack(Items.ENDER_PEARL, 16));
			check(helper, vault.get(0).is(Items.ENDER_PEARL) && vault.get(0).getCount() == 1, "slot holds " + vault.get(0));
			vault.relocateOverflow(owner);
			check(helper, owner.getInventory().countItem(Items.ENDER_PEARL) == 15 && vault.pendingOverflow().isEmpty(), "extras not relocated to the inventory: " + owner.getInventory().countItem(Items.ENDER_PEARL));
			// Menu: putting a stack in places one; the rest stays on the cursor.
			vault.set(1, ItemStack.EMPTY);
			owner.inventoryMenu.setCarried(new ItemStack(Items.SNOWBALL, 16));
			owner.inventoryMenu.clicked(MENU_SLOT + 1, 0, ContainerInput.PICKUP, owner);
			check(helper, vault.get(1).is(Items.SNOWBALL) && vault.get(1).getCount() == 1, "menu placed " + vault.get(1));
			check(helper, owner.inventoryMenu.getCarried().is(Items.SNOWBALL) && owner.inventoryMenu.getCarried().getCount() == 15, "cursor after placing: " + owner.inventoryMenu.getCarried());
			owner.inventoryMenu.setCarried(ItemStack.EMPTY);
			owner.inventoryMenu.clicked(MENU_SLOT + 1, 0, ContainerInput.PICKUP, owner); // take the one back out
			check(helper, vault.get(1).isEmpty() && owner.inventoryMenu.getCarried().is(Items.SNOWBALL) && owner.inventoryMenu.getCarried().getCount() == 1, "pickup: slot " + vault.get(1) + ", cursor " + owner.inventoryMenu.getCarried());
			owner.inventoryMenu.setCarried(ItemStack.EMPTY);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	/** Old saves: a stack of N keeps 1 in its slot and relocates N-1 (inventory first, then dropped). */
	@GameTest
	public void migratesOldBigStacksKeepingOne(GameTestHelper helper) {
		List<ItemStack> old = List.of(
				new ItemStack(Items.COBBLESTONE, 200),
				new ItemStack(Items.ENDER_PEARL, 16),
				ItemStack.EMPTY,
				damaged(Items.DIAMOND_SWORD, 7),
				new ItemStack(Items.SNOWBALL, 1)
		);
		ArtificeVault loaded = parse(helper, stacksTag(helper, old, 4));
		check(helper, loaded.get(0).is(Items.COBBLESTONE) && loaded.get(0).getCount() == 1, "slot 0 should keep 1 cobblestone: " + loaded.get(0));
		check(helper, loaded.get(1).is(Items.ENDER_PEARL) && loaded.get(1).getCount() == 1, "slot 1 should keep 1 pearl: " + loaded.get(1));
		check(helper, ItemStack.matches(loaded.get(3), old.get(3)) && ItemStack.matches(loaded.get(4), old.get(4)), "single items changed");
		check(helper, loaded.selected == 4, "selected slot was not kept");
		int cobble = 0;
		int pearls = 0;
		for (ItemStack stack : loaded.pendingOverflow()) {
			check(helper, stack.getCount() <= stack.getMaxStackSize(), "oversized overflow chunk " + stack);
			cobble += stack.is(Items.COBBLESTONE) ? stack.getCount() : 0;
			pearls += stack.is(Items.ENDER_PEARL) ? stack.getCount() : 0;
		}
		check(helper, cobble == 199 && pearls == 15, "overflow should hold N-1: cobble " + cobble + ", pearls " + pearls);

		ServerPlayer withRoom = owner(helper);
		try {
			loaded.relocateOverflow(withRoom);
			check(helper, loaded.pendingOverflow().isEmpty(), "overflow not cleared");
			check(helper, withRoom.getInventory().countItem(Items.COBBLESTONE) == 199 && withRoom.getInventory().countItem(Items.ENDER_PEARL) == 15, "extras did not go into the inventory");
			check(helper, helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(withRoom.blockPosition()).inflate(8)).isEmpty(), "dropped although the inventory had room");
		} finally {
			cleanup(helper, withRoom);
		}

		// Full inventory: the extras are dropped at the player.
		ArtificeVault again = parse(helper, stacksTag(helper, List.of(new ItemStack(Items.GOLD_INGOT, 40)), 0));
		ServerPlayer noRoom = owner(helper);
		try {
			for (int i = 0; i < 36; i++) {
				noRoom.getInventory().setItem(i, new ItemStack(Items.DIRT, 64));
			}
			again.relocateOverflow(noRoom);
			int gold = 0;
			for (ItemEntity entity : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(noRoom.blockPosition()).inflate(8))) {
				gold += entity.getItem().is(Items.GOLD_INGOT) ? entity.getItem().getCount() : 0;
			}
			check(helper, gold == 39 && again.get(0).getCount() == 1, "full inventory: expected 39 gold dropped, got " + gold);
		} finally {
			cleanup(helper, noRoom);
		}
		helper.succeed();
	}

	@GameTest
	public void migratesEightSlotVaultOverflow(GameTestHelper helper) {
		List<ItemStack> eight = List.of(
				new ItemStack(Items.COBBLESTONE, 32),
				new ItemStack(Items.ENDER_PEARL, 8),
				new ItemStack(Items.BREAD, 4),
				ItemStack.EMPTY,
				ItemStack.EMPTY,
				new ItemStack(Items.DIRT, 16),
				new ItemStack(Items.OAK_LOG, 7),
				new ItemStack(Items.DIAMOND, 3)
		);
		ArtificeVault packed = parse(helper, stacksTag(helper, eight, 7));
		check(helper, packed.get(0).is(Items.COBBLESTONE) && packed.get(1).is(Items.ENDER_PEARL) && packed.get(2).is(Items.BREAD), "slots 0-2 not kept");
		check(helper, packed.get(3).is(Items.DIRT) && packed.get(4).is(Items.OAK_LOG), "slots 5-6 did not pack into empty slots 3-4: " + packed.get(3) + ", " + packed.get(4));
		for (int i = 0; i < ArtificeVault.SIZE; i++) {
			check(helper, packed.get(i).getCount() == 1, "slot " + i + " holds more than one: " + packed.get(i));
		}
		check(helper, packed.selected == 0, "out-of-range selected slot was not clamped: " + packed.selected);
		ServerPlayer player = owner(helper);
		try {
			ArtificeVault vault = ArtificeServer.vault(player);
			packed.relocateOverflow(player);
			for (ItemStack original : eight) {
				if (original.isEmpty()) {
					continue;
				}
				int inVault = 0;
				for (int i = 0; i < ArtificeVault.SIZE; i++) {
					inVault += packed.get(i).is(original.getItem()) ? 1 : 0;
				}
				int total = inVault + player.getInventory().countItem(original.getItem());
				check(helper, total == original.getCount(), original.getItem() + ": " + total + " after migration, expected " + original.getCount());
			}
			check(helper, vault != null, "no vault");
		} finally {
			cleanup(helper, player);
		}
		helper.succeed();
	}

	@GameTest
	public void vaultSavesAndLoads(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ItemStack named = new ItemStack(Items.COBBLESTONE);
			named.set(DataComponents.CUSTOM_NAME, Component.literal("Pile"));
			ArtificeVault vault = vaultWith(helper, owner, 0, new ItemStack(Items.SNOWBALL));
			vault.set(1, named);
			vault.set(2, damaged(Items.DIAMOND_SWORD, 12));
			RegistryOps<Tag> ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
			ArtificeVault back = ArtificeVault.CODEC.parse(ops, ArtificeVault.CODEC.encodeStart(ops, vault).getOrThrow()).getOrThrow();
			for (int i = 0; i < ArtificeVault.SIZE; i++) {
				check(helper, ItemStack.matches(vault.get(i), back.get(i)), "codec round trip changed slot " + i + ": " + back.get(i));
			}
			// Pre-TIN-8 format (plain item stacks): a stack of 8 keeps one, 7 relocate.
			CompoundTag legacy = new CompoundTag();
			net.minecraft.nbt.ListTag items = new net.minecraft.nbt.ListTag();
			items.add(ItemStack.OPTIONAL_CODEC.encodeStart(ops, new ItemStack(Items.BREAD, 8)).getOrThrow());
			legacy.put("items", items);
			ArtificeVault oldVault = ArtificeVault.CODEC.parse(ops, legacy).getOrThrow();
			check(helper, oldVault.get(0).is(Items.BREAD) && oldVault.get(0).getCount() == 1, "legacy vault slot: " + oldVault.get(0));
			check(helper, oldVault.pendingOverflow().size() == 1 && oldVault.pendingOverflow().getFirst().getCount() == 7, "legacy extras: " + oldVault.pendingOverflow());
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	/** Extras that reach a slot at runtime (a stack written back) are relocated by the server tick. */
	@GameTest
	public void tickRelocatesRuntimeExtras(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = vaultWith(helper, owner, 0, new ItemStack(Items.STICK));
			vault.set(2, new ItemStack(Items.ARROW, 10));
			check(helper, vault.get(2).getCount() == 1 && vault.hasOverflow(), "set did not keep one");
			// What the END_SERVER_TICK handler does.
			if (vault.hasOverflow()) {
				vault.relocateOverflow(owner);
			}
			check(helper, everywhere(helper, owner, vault, Items.ARROW) == 10, "arrows lost or duplicated");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}
}

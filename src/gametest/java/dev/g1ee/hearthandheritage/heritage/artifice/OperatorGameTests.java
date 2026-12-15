package dev.g1ee.hearthandheritage.heritage.artifice;

import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import dev.g1ee.hhtest.fakedisarm.FakeDisarmMod;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * Operator heritage GameTests: operators get Operator, can choose Artifice with their own vault,
 * the owner's vault is never touched, and losing operator rolls from the (empty) basic pool or,
 * for the owner, returns to Artifice.
 */
public final class OperatorGameTests {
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

	private static PlayerList players(GameTestHelper helper) {
		return helper.getLevel().getServer().getPlayerList();
	}

	/**
	 * /op through the real PlayerList path (the mixin picks it up; no manual refresh). The GameTest
	 * server's op-permission-level is 0, so pass the gamemaster level explicitly (a default dedicated
	 * server's /op grants 4).
	 */
	private static void op(GameTestHelper helper, ServerPlayer player) {
		op(helper, player, LevelBasedPermissionSet.GAMEMASTER);
	}

	private static void op(GameTestHelper helper, ServerPlayer player, LevelBasedPermissionSet level) {
		players(helper).op(player.nameAndId(), Optional.of(level), Optional.empty());
	}

	private static void deop(GameTestHelper helper, ServerPlayer player) {
		players(helper).deop(player.nameAndId());
	}

	private static void cleanup(GameTestHelper helper, ServerPlayer... list) {
		for (ServerPlayer player : list) {
			if (players(helper).isOp(player.nameAndId())) {
				deop(helper, player);
			}
			FakeDisarmMod.disarm(player);
			ArtificeTestHooks.revokeTestOwner(player);
			players(helper).remove(player);
		}
	}

	private static boolean is(Identifier a, Identifier b) {
		return a != null && a.equals(b);
	}

	/** Artifice loadout in the owner's real vault: sword, pickaxe, 8 bread, 16 cobblestone, bow. */
	private static ArtificeVault ownerLoadout(GameTestHelper helper, ServerPlayer owner) {
		ArtificeVault vault = ArtificeServer.vault(owner);
		check(helper, vault != null, "owner has no vault");
		vault.set(0, new ItemStack(Items.DIAMOND_SWORD));
		vault.set(1, new ItemStack(Items.IRON_PICKAXE));
		vault.set(2, new ItemStack(Items.BREAD));
		vault.set(3, new ItemStack(Items.COBBLESTONE));
		vault.set(4, new ItemStack(Items.BOW));
		return vault;
	}

	private static void assertOwnerLoadout(GameTestHelper helper, ArtificeVault vault, String when) {
		check(helper, vault.get(0).is(Items.DIAMOND_SWORD) && vault.get(1).is(Items.IRON_PICKAXE)
				&& vault.get(2).is(Items.BREAD) && vault.get(2).getCount() == 1
				&& vault.get(3).is(Items.COBBLESTONE) && vault.get(3).getCount() == 1
				&& vault.get(4).is(Items.BOW), "owner's vault changed " + when);
	}

	@GameTest
	public void firstJoinRollsFromEmptyPool(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		try {
			check(helper, Heritages.basicPool().isEmpty(), "basic pool is not empty");
			check(helper, HeritageServer.heritage(player) == null, "first join gave a heritage from an empty pool");
			check(helper, ArtificeServer.vault(player) == null, "first join gave Artifice access");
			helper.succeed();
		} finally {
			cleanup(helper, player);
		}
	}

	@GameTest
	public void opGetsOperator(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		try {
			op(helper, player, LevelBasedPermissionSet.MODERATOR);
			check(helper, !HeritageServer.isOperator(player) && HeritageServer.heritage(player) == null, "level-1 op counted as Operator");
			op(helper, player);
			check(helper, HeritageServer.isOperator(player), "op did not give operator permission");
			check(helper, is(HeritageServer.heritage(player), Heritages.OPERATOR.id()), "op did not give the Operator heritage");
			check(helper, HeritageServer.operatorChoice(player) == null, "operator starts with a choice");
			check(helper, Heritages.OPERATOR_TIER.isAscended(), "Operator is not Ascended");
			check(helper, ArtificeServer.vault(player) == null, "unchosen operator has Artifice access");
			check(helper, Heritages.choosableByOperators().contains(Heritages.ARTIFICE)
					&& !Heritages.choosableByOperators().contains(Heritages.OPERATOR), "wrong operator choices");
			helper.succeed();
		} finally {
			cleanup(helper, player);
		}
	}

	@GameTest
	public void operatorChoosesArtificeWithOwnVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		ServerPlayer operator = player(helper);
		try {
			ArtificeVault ownerVault = ownerLoadout(helper, owner);
			op(helper, operator);
			HeritageServer.chooseForTest(operator, Heritages.ARTIFICE.id());
			check(helper, is(HeritageServer.activeHeritage(operator), Heritages.ARTIFICE.id()), "choice not applied");
			ArtificeVault mine = ArtificeServer.vault(operator);
			check(helper, mine != null, "operator who chose Artifice has no vault");
			check(helper, mine != ownerVault, "operator got the owner's vault");
			for (int i = 0; i < ArtificeVault.SIZE; i++) {
				check(helper, mine.get(i).isEmpty(), "operator's new vault is not empty");
			}
			// Using it: their own items, their own toggle.
			mine.set(0, new ItemStack(Items.GOLDEN_AXE));
			ArtificeServer.toggleForTest(operator, true);
			check(helper, Artifice.isActive(operator) && mine.active, "operator could not toggle Artifice");
			check(helper, !ownerVault.active, "operator's toggle reached the owner");
			assertOwnerLoadout(helper, ownerVault, "after an operator chose Artifice");
			check(helper, ArtificeServer.vault(owner) == ownerVault, "owner lost their vault");
			// Every Artifice disarm guarantee holds for the operator too.
			operator.getInventory().setItem(0, new ItemStack(Items.STICK));
			operator.getInventory().setSelectedSlot(0);
			FakeDisarmMod.disarm(operator);
			check(helper, mine.get(0).is(Items.GOLDEN_AXE), "operator's Artifice stack was disarmed");
			helper.succeed();
		} finally {
			cleanup(helper, operator, owner);
		}
	}

	@GameTest
	public void switchingBackToChooserKeepsVault(GameTestHelper helper) {
		ServerPlayer operator = player(helper);
		try {
			op(helper, operator);
			HeritageServer.chooseForTest(operator, Heritages.ARTIFICE.id());
			ArtificeVault mine = ArtificeServer.vault(operator);
			check(helper, mine != null, "no vault after choosing Artifice");
			mine.set(2, new ItemStack(Items.DIAMOND));
			ArtificeServer.toggleForTest(operator, true);
			// Back to the Operator chooser.
			HeritageServer.chooseForTest(operator, null);
			check(helper, HeritageServer.operatorChoice(operator) == null && is(HeritageServer.heritage(operator), Heritages.OPERATOR.id()), "did not return to the chooser");
			check(helper, ArtificeServer.vault(operator) == null && !Artifice.isActive(operator), "Artifice still on after switching away");
			check(helper, !mine.active, "stored vault left active");
			// Choosing Artifice again finds the same stored vault, off.
			HeritageServer.chooseForTest(operator, Heritages.ARTIFICE.id());
			ArtificeVault again = ArtificeServer.vault(operator);
			check(helper, again != null && again.get(2).is(Items.DIAMOND) && again.get(2).getCount() == 1, "vault not kept across switching");
			check(helper, !again.active, "Artifice came back on by itself");
			helper.succeed();
		} finally {
			cleanup(helper, operator);
		}
	}

	@GameTest
	public void nonOperatorCannotChoose(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		ServerPlayer operator = player(helper);
		try {
			HeritageServer.chooseForTest(player, Heritages.ARTIFICE.id());
			check(helper, HeritageServer.heritage(player) == null && HeritageServer.activeHeritage(player) == null, "non-op choice accepted");
			check(helper, ArtificeServer.vault(player) == null, "non-op got Artifice");
			// Operators can only choose registered, choosable heritages.
			op(helper, operator);
			HeritageServer.chooseForTest(operator, Identifier.withDefaultNamespace("stone"));
			HeritageServer.chooseForTest(operator, Heritages.OPERATOR.id());
			check(helper, HeritageServer.operatorChoice(operator) == null, "invalid choice accepted");
			helper.succeed();
		} finally {
			cleanup(helper, player, operator);
		}
	}

	@GameTest
	public void deopNonOwnerRollsEmptyPool(GameTestHelper helper) {
		ServerPlayer operator = player(helper);
		try {
			op(helper, operator);
			HeritageServer.chooseForTest(operator, Heritages.ARTIFICE.id());
			ArtificeVault mine = ArtificeServer.vault(operator);
			check(helper, mine != null, "no vault after choosing Artifice");
			ArtificeServer.toggleForTest(operator, true);
			deop(helper, operator);
			check(helper, !HeritageServer.isOperator(operator), "deop did not remove permission");
			check(helper, HeritageServer.heritage(operator) == null, "de-opped player kept a heritage (pool is empty)");
			check(helper, HeritageServer.operatorChoice(operator) == null && HeritageServer.activeHeritage(operator) == null, "choice survived deop");
			check(helper, ArtificeServer.vault(operator) == null && !Artifice.isActive(operator), "de-opped player kept Artifice");
			check(helper, !mine.active, "Artifice left on after deop");
			// Forged packets after deop are rejected.
			HeritageServer.chooseForTest(operator, Heritages.ARTIFICE.id());
			ArtificeServer.toggleForTest(operator, true);
			check(helper, ArtificeServer.vault(operator) == null, "de-opped player could choose again");
			helper.succeed();
		} finally {
			cleanup(helper, operator);
		}
	}

	@GameTest
	public void ownerOpAndDeopKeepsRealVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = ownerLoadout(helper, owner);
			ArtificeServer.toggleForTest(owner, true);
			op(helper, owner);
			check(helper, is(HeritageServer.heritage(owner), Heritages.OPERATOR.id()), "opped owner is not Operator");
			check(helper, ArtificeServer.vault(owner) == null && !vault.active, "Artifice still on in the chooser");
			assertOwnerLoadout(helper, vault, "after op");
			HeritageServer.chooseForTest(owner, Heritages.ARTIFICE.id());
			check(helper, ArtificeServer.vault(owner) == vault, "opped owner choosing Artifice did not get the real vault");
			HeritageServer.chooseForTest(owner, null);
			assertOwnerLoadout(helper, vault, "after switching away");
			HeritageServer.chooseForTest(owner, Heritages.ARTIFICE.id());
			deop(helper, owner);
			check(helper, is(HeritageServer.heritage(owner), Heritages.ARTIFICE.id()), "de-opped owner did not go back to Artifice");
			check(helper, ArtificeServer.vault(owner) == vault, "de-opped owner lost the real vault");
			assertOwnerLoadout(helper, vault, "after deop");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	// --- shift-click can never move items INTO Artifice ------------------------------------------

	private static void assertShiftClickNeverEntersArtifice(GameTestHelper helper, ServerPlayer player, ArtificeVault vault) {
		// Partly filled vault: a mergeable cobblestone stack and empty slots.
		for (int i = 0; i < ArtificeVault.SIZE; i++) {
			vault.set(i, ItemStack.EMPTY);
		}
		vault.set(3, new ItemStack(Items.COBBLESTONE));
		net.minecraft.world.inventory.InventoryMenu menu = player.inventoryMenu;
		net.minecraft.world.entity.player.Inventory inventory = player.getInventory();
		// Every kind of source slot: crafting grid, armor, main inventory, hotbar, offhand.
		int[] sources = {1, 2, 3, 4, 5, 9, 20, 35, 36, 40, 44, 45};
		for (int source : sources) {
			ItemStack stack = source == 5 ? new ItemStack(Items.IRON_HELMET) : new ItemStack(Items.COBBLESTONE, 32);
			menu.getSlot(source).set(stack);
			java.util.List<ItemStack> before = vault.copies();
			menu.clicked(source, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, player);
			for (int i = 0; i < ArtificeVault.SIZE; i++) {
				check(helper, ItemStack.matches(before.get(i), vault.get(i)), "shift-click from menu slot " + source + " changed Artifice slot " + i);
			}
			inventory.clearContent();
			for (int i = 1; i < 5; i++) {
				menu.getSlot(i).set(ItemStack.EMPTY);
			}
			menu.setCarried(ItemStack.EMPTY);
		}
		// Everything else full: the only free or mergeable space left is in Artifice. Still nothing goes in.
		for (int i = 9; i < 45; i++) {
			menu.getSlot(i).set(new ItemStack(Items.DIRT, 64));
		}
		for (int source : new int[] {1, 9, 36, 45}) {
			ItemStack moving = new ItemStack(Items.COBBLESTONE, 32);
			if (source == 9 || source == 36) {
				menu.getSlot(source).set(moving);
			} else {
				menu.getSlot(source).set(moving);
			}
			java.util.List<ItemStack> before = vault.copies();
			menu.clicked(source, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, player);
			for (int i = 0; i < ArtificeVault.SIZE; i++) {
				check(helper, ItemStack.matches(before.get(i), vault.get(i)), "shift-click with a full inventory from slot " + source + " reached Artifice slot " + i);
			}
			check(helper, menu.getSlot(source).getItem().is(Items.COBBLESTONE) || menu.getSlot(source).getItem().is(Items.DIRT), "item vanished from slot " + source);
			menu.getSlot(source).set(source == 9 || source == 36 ? new ItemStack(Items.DIRT, 64) : ItemStack.EMPTY);
		}
		// A (modded) quick-move that asks for a range covering every slot, Artifice included.
		try {
			java.lang.reflect.Method move = net.minecraft.world.inventory.AbstractContainerMenu.class
					.getDeclaredMethod("moveItemStackTo", ItemStack.class, int.class, int.class, boolean.class);
			move.setAccessible(true);
			for (boolean backwards : new boolean[] {false, true}) {
				java.util.List<ItemStack> before = vault.copies();
				ItemStack moving = new ItemStack(Items.COBBLESTONE, 64);
				// Inside the owner's own click scope (where Artifice slots are live), as a modded
				// quickMoveStack override would run.
				check(helper, Artifice.enterClick(menu, player), "could not open the click scope");
				try {
					move.invoke(menu, moving, 0, menu.slots.size(), backwards);
				} finally {
					Artifice.exitClick();
				}
				for (int i = 0; i < ArtificeVault.SIZE; i++) {
					check(helper, ItemStack.matches(before.get(i), vault.get(i)), "full-range moveItemStackTo reached Artifice slot " + i);
				}
			}
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
		inventory.clearContent();
		// Shift-clicking OUT of an Artifice slot still works (into the normal inventory).
		menu.clicked(InventoryMenu_FIRST_ARTIFICE + 3, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, player);
		check(helper, vault.get(3).isEmpty() && inventory.countItem(Items.COBBLESTONE) == 1, "shift-click out of Artifice did not move the stack to the inventory");
	}

	private static final int InventoryMenu_FIRST_ARTIFICE = net.minecraft.world.inventory.InventoryMenu.SHIELD_SLOT + 1;

	@GameTest
	public void shiftClickNeverEntersOwnerArtifice(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = ArtificeServer.vault(owner);
			check(helper, vault != null, "owner has no vault");
			assertShiftClickNeverEntersArtifice(helper, owner, vault);
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void shiftClickNeverEntersOperatorArtifice(GameTestHelper helper) {
		ServerPlayer operator = player(helper);
		try {
			op(helper, operator);
			HeritageServer.chooseForTest(operator, Heritages.ARTIFICE.id());
			ArtificeVault vault = ArtificeServer.vault(operator);
			check(helper, vault != null, "operator has no vault");
			assertShiftClickNeverEntersArtifice(helper, operator, vault);
			helper.succeed();
		} finally {
			cleanup(helper, operator);
		}
	}
}

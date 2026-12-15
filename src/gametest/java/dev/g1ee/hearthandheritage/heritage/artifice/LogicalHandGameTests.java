package dev.g1ee.hearthandheritage.heritage.artifice;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.datafixers.util.Pair;
import dev.g1ee.hearthandheritage.heritage.HeritageServer;
import dev.g1ee.hearthandheritage.heritage.Heritages;
import dev.g1ee.hhtest.fakedisarm.FakeDisarmMod;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * TIN-7: while Artifice is on, game logic and commands see the selected Artifice stack as the main
 * hand, but nothing can write, move or copy it through the main hand, and other players only ever
 * receive the hotbar item. Also: taking items out of the Artifice slots (t705u).
 */
public final class LogicalHandGameTests {
	private static final int FIRST = InventoryMenu.SHIELD_SLOT + 1;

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
		MinecraftServer server = helper.getLevel().getServer();
		for (ServerPlayer player : players) {
			if (server.getPlayerList().isOp(player.nameAndId())) {
				server.getPlayerList().deop(player.nameAndId());
			}
			FakeDisarmMod.disarm(player);
			ArtificeTestHooks.revokeTestOwner(player);
			server.getPlayerList().remove(player);
		}
	}

	/** Hotbar: a stick (selected). Artifice: sword, pickaxe, bread, cobblestone, bow (one each, the Artifice max); on, slot 0. */
	private static ArtificeVault loadout(GameTestHelper helper, ServerPlayer player) {
		player.getInventory().setSelectedSlot(0);
		player.getInventory().setItem(0, new ItemStack(Items.STICK));
		ArtificeVault vault = ArtificeServer.vault(player);
		check(helper, vault != null, "no Artifice vault");
		fill(vault);
		ArtificeServer.toggleForTest(player, true);
		ArtificeServer.selectForTest(player, 0);
		return vault;
	}

	private static void fill(ArtificeVault vault) {
		vault.set(0, new ItemStack(Items.DIAMOND_SWORD));
		vault.set(1, new ItemStack(Items.IRON_PICKAXE));
		vault.set(2, new ItemStack(Items.BREAD));
		vault.set(3, new ItemStack(Items.COBBLESTONE));
		vault.set(4, new ItemStack(Items.BOW));
	}

	/** Result of a command, or -1 if it failed (e.g. a failed {@code execute if}). */
	private static int command(GameTestHelper helper, String command) {
		MinecraftServer server = helper.getLevel().getServer();
		try {
			return server.getCommands().getDispatcher().execute(command, server.createCommandSourceStack().withSuppressedOutput());
		} catch (CommandSyntaxException e) {
			return -1;
		}
	}

	/** Every copy of {@code item} the player could have: vault, inventory, cursor, and item entities nearby. */
	private static int count(GameTestHelper helper, ServerPlayer player, Item item) {
		int total = 0;
		ArtificeVault vault = ArtificeServer.vault(player);
		if (vault != null) {
			for (int i = 0; i < ArtificeVault.SIZE; i++) {
				total += vault.get(i).is(item) ? vault.get(i).getCount() : 0;
			}
		}
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			total += stack.is(item) ? stack.getCount() : 0;
		}
		ItemStack carried = player.inventoryMenu.getCarried();
		total += carried.is(item) ? carried.getCount() : 0;
		AABB box = new AABB(player.blockPosition()).inflate(16);
		for (ItemEntity entity : helper.getLevel().getEntitiesOfClass(ItemEntity.class, box)) {
			total += entity.getItem().is(item) ? entity.getItem().getCount() : 0;
		}
		return total;
	}

	private static void clearDrops(GameTestHelper helper, ServerPlayer player) {
		AABB box = new AABB(player.blockPosition()).inflate(16);
		helper.getLevel().getEntitiesOfClass(ItemEntity.class, box).forEach(ItemEntity::discard);
	}

	// --- logical reads ---------------------------------------------------------------------------

	@GameTest
	public void gameLogicAndCommandsReadArtificeItem(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			String target = owner.getStringUUID();
			check(helper, owner.getMainHandItem() == vault.get(0), "game logic does not see the Artifice sword as the main hand: " + owner.getMainHandItem());
			check(helper, owner.getItemInHand(InteractionHand.MAIN_HAND).is(Items.DIAMOND_SWORD), "getItemInHand(MAIN_HAND) is not the Artifice sword");
			check(helper, owner.getSlot(EquipmentSlot.MAINHAND.getIndex(98)) != null, "no weapon.mainhand slot access");
			check(helper, owner.getInventory().getSelectedItem().is(Items.STICK), "the real hotbar item changed");
			check(helper, FakeDisarmMod.readMainHand(owner).is(Items.STICK), "another mod's code saw the Artifice stack");
			// Commands
			check(helper, command(helper, "execute if items entity " + target + " weapon.mainhand minecraft:diamond_sword") > 0, "execute if items does not see the Artifice sword");
			check(helper, command(helper, "execute if items entity " + target + " weapon.mainhand minecraft:stick") <= 0, "execute if items still sees the hotbar stick");
			check(helper, command(helper, "execute if entity @a[name=" + owner.getScoreboardName() + ",nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}}]") > 0, "SelectedItem NBT (nbt= selector) is not the Artifice sword");
			check(helper, command(helper, "data get entity " + target + " SelectedItem.id") == "minecraft:diamond_sword".length(), "/data get SelectedItem is not the Artifice sword");
			// Another slot, then off again
			ArtificeServer.selectForTest(owner, 4);
			check(helper, command(helper, "execute if items entity " + target + " weapon.mainhand minecraft:bow") > 0, "selection change not reported");
			ArtificeServer.toggleForTest(owner, false);
			check(helper, owner.getMainHandItem().is(Items.STICK), "with Artifice off the main hand is not the hotbar item");
			check(helper, command(helper, "execute if items entity " + target + " weapon.mainhand minecraft:stick") > 0, "with Artifice off commands do not see the hotbar item");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void mainHandWritesNeverReachTheVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			String target = owner.getStringUUID();
			// /item replace and setItemInHand write the hotbar slot
			command(helper, "item replace entity " + target + " weapon.mainhand with minecraft:dirt 3");
			check(helper, owner.getInventory().getSelectedItem().is(Items.DIRT), "/item replace weapon.mainhand did not write the hotbar slot");
			check(helper, vault.get(0).is(Items.DIAMOND_SWORD), "/item replace weapon.mainhand reached the vault");
			owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE));
			check(helper, owner.getInventory().getSelectedItem().is(Items.APPLE) && vault.get(0).is(Items.DIAMOND_SWORD), "setItemInHand did not go to the hotbar");
			// /clear and every disarm route while active
			command(helper, "clear " + target);
			owner.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
			owner.getMainHandItem(); // trusted read, then a vanilla-style disarm of what it returned
			FakeDisarmMod.stripEverything(owner);
			check(helper, vault.get(0).is(Items.DIAMOND_SWORD) && vault.get(0).getCount() == 1, "sword lost to /clear or a disarm");
			check(helper, vault.get(2).is(Items.BREAD) && vault.get(2).getCount() == 1, "bread changed by /clear or a disarm");
			check(helper, owner.getMainHandItem() == vault.get(0), "logical main hand lost after disarm");
			helper.succeed();
		} finally {
			cleanup(helper, owner);
		}
	}

	@GameTest
	public void noDuplicationThroughTheMainHand(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			clearDrops(helper, owner);
			String target = owner.getStringUUID();
			// /item modify edits the hotbar item, /item ... from entity copies the hotbar item
			command(helper, "item modify entity " + target + " weapon.mainhand {function:\"minecraft:set_count\",count:5}");
			check(helper, owner.getInventory().getSelectedItem().is(Items.STICK) && owner.getInventory().getSelectedItem().getCount() == 5, "/item modify did not edit the hotbar stick");
			command(helper, "item replace entity " + target + " hotbar.5 from entity " + target + " weapon.mainhand");
			check(helper, owner.getInventory().getItem(5).is(Items.STICK), "/item replace from weapon.mainhand did not copy the hotbar item");
			check(helper, count(helper, owner, Items.DIAMOND_SWORD) == 1, "the Artifice sword was duplicated by /item");
			// F (swap hands) swaps the hotbar item with the off hand
			owner.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
			owner.connection.handlePlayerAction(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
			check(helper, owner.getOffhandItem().is(Items.STICK), "swap hands did not move the hotbar stick: offhand " + owner.getOffhandItem() + ", hotbar " + owner.getInventory().getSelectedItem());
			check(helper, !owner.getOffhandItem().is(Items.DIAMOND_SWORD) && vault.get(0).is(Items.DIAMOND_SWORD), "swap hands moved the Artifice sword");
			// Q drops the hotbar item
			owner.getInventory().setItem(0, new ItemStack(Items.APPLE));
			owner.drop(false);
			check(helper, count(helper, owner, Items.DIAMOND_SWORD) == 1 && vault.get(0).is(Items.DIAMOND_SWORD), "Q dropped or copied the Artifice sword");
			check(helper, count(helper, owner, Items.APPLE) == 1, "Q did not drop the hotbar apple");
			// A totem used from Artifice is paid for by the vanilla hotbar item, once; the Artifice totem stays
			vault.set(1, new ItemStack(Items.TOTEM_OF_UNDYING));
			ArtificeServer.selectForTest(owner, 1);
			owner.getInventory().setItem(0, new ItemStack(Items.FLINT, 2));
			owner.setHealth(1.0F);
			owner.hurtServer(helper.getLevel(), owner.damageSources().generic(), 100.0F);
			check(helper, owner.isAlive(), "the Artifice totem did not save the player");
			check(helper, vault.get(1).is(Items.TOTEM_OF_UNDYING) && count(helper, owner, Items.TOTEM_OF_UNDYING) == 1, "the Artifice totem was used up or copied");
			check(helper, owner.getInventory().getItem(0).is(Items.FLINT) && owner.getInventory().getItem(0).getCount() == 1, "the vanilla flint did not pay exactly once: " + owner.getInventory().getItem(0));
			check(helper, count(helper, owner, Items.DIAMOND_SWORD) == 1 && count(helper, owner, Items.BREAD) == 1, "items duplicated");
			helper.succeed();
		} finally {
			clearDrops(helper, owner);
			cleanup(helper, owner);
		}
	}

	// --- what other players receive -----------------------------------------------------------------

	@GameTest
	public void othersOnlyReceiveTheHotbarItem(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		ServerPlayer other = player(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			ArtificeServer.selectForTest(owner, 2); // bread
			owner.getFoodData().setFoodLevel(4);
			owner.doTick();
			// Equipment change detection runs on the real hand.
			check(helper, ((LivingEntityTestAccess) () -> owner).lastMainHand().is(Items.STICK), "equipment tracking recorded the Artifice item");
			// Start eating the Artifice bread.
			owner.gameMode.useItem(owner, helper.getLevel(), owner.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND);
			check(helper, owner.isUsingItem() && owner.getUseItem().is(Items.BREAD), "did not start eating the Artifice bread");
			// What a newly tracking player is sent.
			List<Packet<?>> packets = new ArrayList<>();
			ServerEntity entity = new ServerEntity(helper.getLevel(), owner, 1, false, new ServerEntity.Synchronizer() {
				@Override
				public void sendToTrackingPlayers(Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener> packet) {
				}

				@Override
				public void sendToTrackingPlayersAndSelf(Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener> packet) {
				}

				@Override
				public void sendToTrackingPlayersFiltered(Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener> packet, Predicate<ServerPlayer> filter) {
				}
			});
			entity.sendPairingData(other, packets::add);
			boolean sawEquipment = false;
			for (Packet<?> packet : packets) {
				if (packet instanceof ClientboundSetEquipmentPacket equipment) {
					for (Pair<EquipmentSlot, ItemStack> pair : equipment.getSlots()) {
						if (pair.getFirst() == EquipmentSlot.MAINHAND) {
							sawEquipment = true;
							check(helper, pair.getSecond().is(Items.STICK), "others were sent the Artifice item as equipment: " + pair.getSecond());
						}
					}
				}
				if (packet instanceof ClientboundSetEntityDataPacket data) {
					for (SynchedEntityData.DataValue<?> value : data.packedItems()) {
						if (value.value() instanceof Byte b && value.id() == livingFlagsId()) {
							check(helper, (b & 1) == 0, "others were told the player is using an item (Artifice use animation)");
						}
					}
				}
			}
			check(helper, sawEquipment, "no main-hand equipment in pairing data");
			check(helper, ArtificeBroadcast.forOthers(owner, new ClientboundSetEntityDataPacket(owner.getId(),
					List.of(SynchedEntityData.DataValue.create(dev.g1ee.hearthandheritage.mixin.LivingEntityAccessor.hh$livingFlags(), (byte) 1)))) != null, "filter failed");
			owner.stopUsingItem();
			check(helper, vault.get(2).is(Items.BREAD), "bread lost");
			helper.succeed();
		} finally {
			cleanup(helper, owner, other);
		}
	}

	private static int livingFlagsId() {
		return dev.g1ee.hearthandheritage.mixin.LivingEntityAccessor.hh$livingFlags().id();
	}

	/** Reads LivingEntity.lastEquipmentItems[MAINHAND] reflectively. */
	@FunctionalInterface
	private interface LivingEntityTestAccess {
		ServerPlayer player();

		@SuppressWarnings("unchecked")
		default ItemStack lastMainHand() {
			try {
				var field = net.minecraft.world.entity.LivingEntity.class.getDeclaredField("lastEquipmentItems");
				field.setAccessible(true);
				var map = (java.util.Map<EquipmentSlot, ItemStack>) field.get(player());
				ItemStack stack = map.get(EquipmentSlot.MAINHAND);
				return stack == null ? ItemStack.EMPTY : stack;
			} catch (ReflectiveOperationException e) {
				throw new RuntimeException(e);
			}
		}
	}

	// --- taking items out of the Artifice slots (t705u) ---------------------------------------------

	private static void assertCanTakeOut(GameTestHelper helper, ServerPlayer player, ArtificeVault vault) {
		InventoryMenu menu = player.inventoryMenu;
		player.getInventory().clearContent();
		menu.setCarried(ItemStack.EMPTY);
		// Right click: "half" of a one-item Artifice stack is that item; then put it back.
		menu.clicked(FIRST + 2, 1, ContainerInput.PICKUP, player);
		check(helper, menu.getCarried().is(Items.BREAD) && menu.getCarried().getCount() == 1, "right click did not pick up the bread: " + menu.getCarried());
		check(helper, vault.get(2).isEmpty(), "right click left bread in the slot: " + vault.get(2));
		menu.clicked(FIRST + 2, 0, ContainerInput.PICKUP, player);
		check(helper, menu.getCarried().isEmpty() && vault.get(2).getCount() == 1, "putting the bread back failed");
		// Left click: the whole stack onto the cursor, then back.
		menu.clicked(FIRST, 0, ContainerInput.PICKUP, player);
		check(helper, menu.getCarried().is(Items.DIAMOND_SWORD) && vault.get(0).isEmpty(), "left click did not pick up the sword");
		check(helper, menu.getSlot(FIRST).getItem().isEmpty(), "slot view still shows the picked-up sword");
		menu.clicked(FIRST, 0, ContainerInput.PICKUP, player);
		check(helper, menu.getCarried().isEmpty() && vault.get(0).is(Items.DIAMOND_SWORD), "putting the sword back failed");
		// Shift-click out: vanilla routing into the inventory.
		menu.clicked(FIRST + 3, 0, ContainerInput.QUICK_MOVE, player);
		check(helper, vault.get(3).isEmpty(), "shift-click did not move the cobblestone out");
		check(helper, player.getInventory().countItem(Items.COBBLESTONE) == 1, "shift-click lost or duplicated cobblestone");
		// Number key: swap the bow out into hotbar slot 3.
		menu.clicked(FIRST + 4, 3, ContainerInput.SWAP, player);
		check(helper, vault.get(4).isEmpty() && player.getInventory().getItem(3).is(Items.BOW), "number-key swap did not move the bow out");
		// Totals: nothing duplicated or lost.
		check(helper, count(helper, player, Items.BREAD) == 1 && count(helper, player, Items.DIAMOND_SWORD) == 1
				&& count(helper, player, Items.COBBLESTONE) == 1 && count(helper, player, Items.BOW) == 1, "items duplicated or lost while taking them out");
	}

	@GameTest
	public void ownerCanTakeItemsOut(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		ServerPlayer other = player(helper);
		try {
			ArtificeVault vault = loadout(helper, owner);
			clearDrops(helper, owner);
			assertCanTakeOut(helper, owner, vault);
			// A non-owner still can't take anything (their slots are inactive and empty).
			other.inventoryMenu.clicked(FIRST, 0, ContainerInput.PICKUP, other);
			check(helper, other.inventoryMenu.getCarried().isEmpty(), "non-owner picked something up from an Artifice slot");
			helper.succeed();
		} finally {
			cleanup(helper, owner, other);
		}
	}

	@GameTest
	public void operatorCanTakeItemsOutOfOwnVault(GameTestHelper helper) {
		ServerPlayer owner = owner(helper);
		ServerPlayer operator = player(helper);
		try {
			ArtificeVault ownerVault = loadout(helper, owner);
			helper.getLevel().getServer().getPlayerList().op(operator.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
			HeritageServer.chooseForTest(operator, Heritages.ARTIFICE.id());
			ArtificeVault mine = ArtificeServer.vault(operator);
			check(helper, mine != null && mine != ownerVault, "operator has no separate vault");
			fill(mine);
			clearDrops(helper, operator);
			assertCanTakeOut(helper, operator, mine);
			check(helper, ownerVault.get(0).is(Items.DIAMOND_SWORD) && ownerVault.get(3).getCount() == 1, "owner's vault touched");
			helper.succeed();
		} finally {
			cleanup(helper, operator, owner);
		}
	}
}

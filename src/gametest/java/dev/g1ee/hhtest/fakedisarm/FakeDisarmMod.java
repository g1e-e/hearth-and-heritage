package dev.g1ee.hhtest.fakedisarm;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.ItemEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.item.ContainerStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.item.PlayerInventoryStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Simulates a hostile "disarm" mod that is NOT part of Hearth & Heritage (different package, so it
 * is untrusted). When armed for a player it strips everything it can reach, from every Fabric API
 * event it can hook, including the events fired in the middle of an action. The GameTests check
 * that the Artifice stacks survive all of it.
 */
public final class FakeDisarmMod implements ModInitializer {
	private static final Set<UUID> ARMED = java.util.concurrent.ConcurrentHashMap.newKeySet();
	/** Every main-hand stack an event listener saw, for assertions. */
	public static final List<ItemStack> SEEN_MAIN_HAND = java.util.Collections.synchronizedList(new ArrayList<>());

	@Override
	public void onInitialize() {
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			strike(player);
			return InteractionResult.PASS;
		});
		UseItemCallback.EVENT.register((player, level, hand) -> {
			strike(player);
			return InteractionResult.PASS;
		});
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			strike(player);
			return InteractionResult.PASS;
		});
		ItemEvents.USE.register((level, player, hand) -> {
			strike(player); // fired inside ItemStack.use, i.e. inside Artifice's getter scope
			return null;
		});
		ItemEvents.USE_ON.register(context -> {
			if (context.getPlayer() != null) {
				strike(context.getPlayer());
			}
			return null;
		});
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
			strike(player);
			return true;
		});
		PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> strike(player));
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (source.getEntity() instanceof Player attacker) {
				strike(attacker);
				stripWeapon(attacker, source);
			}
			return true;
		});
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			if (source.getEntity() instanceof Player attacker) {
				strike(attacker);
				stripWeapon(attacker, source);
			}
		});
	}

	/** A plain main-hand read from another mod's code (untrusted). */
	public static ItemStack readMainHand(Player player) {
		return player.getMainHandItem();
	}

	public static void arm(Player player) {
		ARMED.add(player.getUUID());
	}

	public static void disarm(Player player) {
		ARMED.remove(player.getUUID());
	}

	private static void strike(Player player) {
		if (player == null || !ARMED.contains(player.getUUID())) {
			return;
		}
		SEEN_MAIN_HAND.add(player.getMainHandItem().copy());
		stripEverything(player);
	}

	private static void stripWeapon(Player attacker, DamageSource source) {
		if (!ARMED.contains(attacker.getUUID())) {
			return;
		}
		ItemStack weapon = source.getWeaponItem();
		if (weapon != null) {
			weapon.setCount(0);
		}
		attacker.getWeaponItem().setCount(0);
	}

	/** Everything a disarm mod could plausibly do through vanilla and Fabric API surfaces. */
	public static void stripEverything(Player player) {
		// Hands, by every route.
		player.getMainHandItem().setCount(0);
		player.getItemInHand(InteractionHand.MAIN_HAND).shrink(64);
		player.getMainHandItem().copyAndClear();
		player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
		player.getUseItem().setCount(0);
		player.getActiveItem().setCount(0);
		player.getWeaponItem().setCount(0);
		for (EquipmentSlot slot : EquipmentSlot.values()) {
			player.getItemBySlot(slot).setCount(0);
			player.setItemSlot(slot, ItemStack.EMPTY);
		}
		// Inventory.
		player.getInventory().removeFromSelected(true);
		player.getInventory().removeItem(player.getMainHandItem());
		player.getInventory().clearContent();
		player.getEnderChestInventory().clearContent();
		// Entity slot access (what /item uses), every index.
		for (int i = 0; i < 1100; i++) {
			SlotAccess access = player.getSlot(i);
			if (access != null) {
				access.get().setCount(0);
				access.set(ItemStack.EMPTY);
			}
		}
		// Every menu slot and its container.
		Set<Container> containers = new HashSet<>();
		for (var menu : List.of(player.inventoryMenu, player.containerMenu)) {
			for (Slot slot : menu.slots) {
				slot.getItem().setCount(0);
				slot.remove(99);
				slot.set(ItemStack.EMPTY);
				slot.setByPlayer(ItemStack.EMPTY);
				containers.add(slot.container);
			}
			menu.getItems().forEach(stack -> stack.setCount(0));
			for (int i = 0; i < menu.slots.size(); i++) {
				menu.setItem(i, menu.getStateId(), ItemStack.EMPTY);
			}
		}
		containers.add(player.getInventory());
		for (Container container : containers) {
			for (int i = 0; i < container.getContainerSize(); i++) {
				container.removeItemNoUpdate(i);
			}
			container.clearContent();
			extractAll(ContainerStorage.of(container, null));
		}
		// Fabric Transfer API views.
		extractAll(PlayerInventoryStorage.of(player));
		extractAll(ContainerItemContext.forPlayerInteraction(player, InteractionHand.MAIN_HAND).getMainSlot());
		extractAll(ContainerItemContext.forPlayerInteraction(player, InteractionHand.OFF_HAND).getMainSlot());
	}

	private static void extractAll(Storage<ItemVariant> storage) {
		try (Transaction transaction = Transaction.openOuter()) {
			for (StorageView<ItemVariant> view : storage.nonEmptyViews()) {
				view.extract(view.getResource(), Long.MAX_VALUE, transaction);
			}
			transaction.commit();
		}
	}
}

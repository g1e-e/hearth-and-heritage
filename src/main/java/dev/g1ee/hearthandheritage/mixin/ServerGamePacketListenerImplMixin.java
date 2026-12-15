package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.living.LivingSwapItemsEvent;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.PiercingWeapon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Packet-level checks (range, enabled, cooldown, piercing) look at a copy of the Artifice stack. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerGamePacketListenerImplMixin {
	@WrapMethod(method = "handleUseItem")
	private void hh$handleUseItem(ServerboundUseItemPacket packet, Operation<Void> original) {
		try {
			original.call(packet);
		} finally {
			Artifice.clearPending();
		}
	}

	@WrapMethod(method = "handleUseItemOn")
	private void hh$handleUseItemOn(ServerboundUseItemOnPacket packet, Operation<Void> original) {
		try {
			original.call(packet);
		} finally {
			Artifice.clearPending();
		}
	}

	@WrapOperation(method = {"handleUseItem", "handleUseItemOn"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$useGate(ServerPlayer player, InteractionHand hand, Operation<ItemStack> original) {
		return Artifice.pendingView(player, hand, original.call(player, hand));
	}

	@WrapOperation(method = "handleInteract", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$interactGate(ServerPlayer player, InteractionHand hand, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(player, hand);
		ItemStack view = hand == InteractionHand.MAIN_HAND ? Artifice.view(player) : null;
		return view != null ? view : real;
	}

	@WrapOperation(method = "handleAttack", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$attackGate(ServerPlayer player, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(player);
		ItemStack view = Artifice.view(player);
		return view != null ? view : real;
	}

	@WrapOperation(method = "handlePlayerAction", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;", ordinal = 0))
	private ItemStack hh$stabGate(ServerPlayer player, InteractionHand hand, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(player, hand);
		ItemStack view = hand == InteractionHand.MAIN_HAND ? Artifice.view(player) : null;
		return view != null ? view : real;
	}

	@WrapOperation(method = "handlePlayerAction", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/component/PiercingWeapon;attack(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V"))
	private void hh$scopeStab(PiercingWeapon weapon, LivingEntity attacker, EquipmentSlot slot, Operation<Void> original) {
		Artifice.Frame frame = slot == EquipmentSlot.MAINHAND && attacker instanceof Player player ? Artifice.openFrame(player, InteractionHand.MAIN_HAND) : null;
		if (frame == null) {
			original.call(weapon, attacker, slot);
			return;
		}
		Artifice.enterScope(frame);
		try {
			original.call(weapon, attacker, slot);
		} finally {
			Artifice.exitScope(frame);
			Artifice.closeFrame(frame);
		}
	}

	/** F (swap hands) swaps the real hotbar item with the off hand; the Artifice stack never moves. */
	// NeoForge reads both hands inside its LivingSwapItemsEvent.Hands hook, so the whole hook runs in the visual scope.
	@WrapOperation(method = "handlePlayerAction", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/CommonHooks;onLivingSwapHandItems(Lnet/minecraft/world/entity/LivingEntity;)Lnet/neoforged/neoforge/event/entity/living/LivingSwapItemsEvent$Hands;"))
	private LivingSwapItemsEvent.Hands hh$swapHandsReal(LivingEntity entity, Operation<LivingSwapItemsEvent.Hands> original) {
		Artifice.enterVisual();
		try {
			return original.call(entity);
		} finally {
			Artifice.exitVisual();
		}
	}
}

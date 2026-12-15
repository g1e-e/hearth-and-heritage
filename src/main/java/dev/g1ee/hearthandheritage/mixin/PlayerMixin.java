package dev.g1ee.hearthandheritage.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Attack, mining checks and entity interaction with the Artifice stack. See {@link Artifice}. */
@Mixin(Player.class)
abstract class PlayerMixin {
	private Player hh$self() {
		return (Player) (Object) this;
	}

	// --- attack -------------------------------------------------------------------------------

	/** An Artifice item effect (recovery compass) is active: left click selects, it never attacks. */
	@Inject(method = "attack", at = @At("HEAD"), cancellable = true)
	private void hh$effectNoAttack(Entity target, CallbackInfo ci) {
		Player self = this.hh$self();
		if (!self.level().isClientSide() && Artifice.itemEffectActive(self)) {
			ci.cancel();
		}
	}

	@WrapMethod(method = "attack")
	private void hh$attack(Entity target, Operation<Void> original) {
		Artifice.Frame frame = Artifice.openFrame(this.hh$self(), InteractionHand.MAIN_HAND);
		try {
			original.call(target);
		} finally {
			Artifice.closeFrame(frame);
		}
	}

	@WrapOperation(method = "attack", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getWeaponItem()Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$attackWeapon(Player self, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(self);
		Artifice.Frame frame = Artifice.frame(self);
		if (frame == null) {
			return real;
		}
		Artifice.armDynamicWeapon(frame);
		return Artifice.current(frame);
	}

	@WrapOperation(method = "isSweepAttack", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$sweepItem(Player self, InteractionHand hand, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(self, hand);
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(self) : null;
		return frame != null ? Artifice.current(frame) : real;
	}

	@WrapOperation(method = "itemAttackInteraction", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$attackMainHand(Player self, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(self);
		Artifice.Frame frame = Artifice.frame(self);
		return frame != null ? Artifice.current(frame) : real;
	}

	@WrapOperation(method = "itemAttackInteraction", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;setItemInHand(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)V"))
	private void hh$attackBroke(Player self, InteractionHand hand, ItemStack stack, Operation<Void> original) {
		// A broken Artifice weapon is written back as EMPTY by the frame; the real hand stays.
		if (hand != InteractionHand.MAIN_HAND || Artifice.frame(self) == null) {
			original.call(self, hand, stack);
		}
	}

	// --- ammo ---------------------------------------------------------------------------------

	/** An Artifice bow / crossbow / modded launcher fires the selected vanilla hotbar item, whatever it is. */
	@Inject(method = "getProjectile", at = @At("HEAD"), cancellable = true)
	private void hh$artificeAmmo(ItemStack weapon, CallbackInfoReturnable<ItemStack> cir) {
		ItemStack ammo = Artifice.ammoFor(this.hh$self(), weapon);
		if (ammo != null) {
			cir.setReturnValue(ammo);
		}
	}

	// --- mining checks ------------------------------------------------------------------------

	@WrapOperation(
			method = {"getDestroySpeed", "hasCorrectToolForDrops"},
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;getSelectedItem()Lnet/minecraft/world/item/ItemStack;")
	)
	private ItemStack hh$miningTool(Inventory inventory, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(inventory);
		ItemStack view = Artifice.view(this.hh$self());
		return view != null ? view : real;
	}

	@WrapOperation(method = "blockActionRestricted", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$adventureTool(Player self, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(self);
		ItemStack view = Artifice.view(self);
		return view != null ? view : real;
	}

	// --- entity interaction -------------------------------------------------------------------

	@WrapMethod(method = "interactOn")
	private InteractionResult hh$interactOn(Entity entity, InteractionHand hand, Vec3 location, Operation<InteractionResult> original) {
		Artifice.Frame frame = Artifice.openFrame(this.hh$self(), hand);
		Artifice.gateConsumingUse(frame);
		try {
			return original.call(entity, hand, location);
		} finally {
			Artifice.closeFrame(frame);
		}
	}

	@WrapOperation(method = "interactOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack hh$interactHand(Player self, InteractionHand hand, Operation<ItemStack> original) {
		// Call-through: always run the original (and any other mod's hooks on this call), then substitute.
		ItemStack real = original.call(self, hand);
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(self) : null;
		return frame != null ? Artifice.current(frame) : real;
	}

	/*
	 * Intentional skip (chain-safe): while an Artifice frame owns the main hand, the result of the
	 * use is recorded into the frame instead of being written to the vanilla hand, which is the whole
	 * point of the frame. Outside a frame (and for the off hand) the original write always runs.
	 */
	@WrapOperation(method = "interactOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;setItemInHand(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)V"))
	private void hh$interactSet(Player self, InteractionHand hand, ItemStack stack, Operation<Void> original) {
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(self) : null;
		if (frame != null && Artifice.capture(frame, stack)) {
			// recorded as the frame result
		} else {
			original.call(self, hand, stack);
		}
	}

	@WrapOperation(method = "interactOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;interact(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/InteractionResult;"))
	private InteractionResult hh$scopeEntityInteract(Entity entity, Player player, InteractionHand hand, Vec3 location, Operation<InteractionResult> original) {
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(player) : null;
		if (frame == null) {
			return original.call(entity, player, hand, location);
		}
		// What an entity puts in the hand in exchange (armor stand swap) is a hand-over, not a use-up.
		Artifice.markTransfer(frame);
		Artifice.enterScope(frame);
		try {
			return original.call(entity, player, hand, location);
		} finally {
			Artifice.exitScope(frame);
		}
	}

	@WrapOperation(method = "interactOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;interactLivingEntity(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"))
	private InteractionResult hh$scopeItemInteract(ItemStack stack, Player player, LivingEntity target, InteractionHand hand, Operation<InteractionResult> original) {
		Artifice.Frame frame = hand == InteractionHand.MAIN_HAND ? Artifice.frame(player) : null;
		if (frame == null) {
			return original.call(stack, player, target, hand);
		}
		Artifice.enterScope(frame);
		try {
			return original.call(stack, player, target, hand);
		} finally {
			Artifice.exitScope(frame);
		}
	}
}

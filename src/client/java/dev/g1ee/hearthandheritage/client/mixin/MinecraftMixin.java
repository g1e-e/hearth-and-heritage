package dev.g1ee.hearthandheritage.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.client.artifice.ClientArtifice;
import dev.g1ee.hearthandheritage.client.artifice.ClientArtificeEffects;
import dev.g1ee.hearthandheritage.heritage.artifice.Artifice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Client input: attack/use gating looks at the Artifice stack; number keys pick Artifice slots; while an
 * Artifice item effect is active (recovery compass), clicks become effect intents instead.
 */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@WrapOperation(
			method = {"startAttack", "continueAttack", "startUseItem"},
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;")
	)
	private ItemStack hh$artificeGate(LocalPlayer player, InteractionHand hand, Operation<ItemStack> original) {
		// Always run the original getItemInHand (and any @Redirect / @WrapOperation chained
		// on it). Returning the Artifice view without calling original leaves those hooks
		// unrun: GlitchCore stores the result in startUseItem_stack and later NPEs if it
		// is still null.
		ItemStack held = original.call(player, hand);
		if (hand != InteractionHand.MAIN_HAND) {
			return held;
		}
		ItemStack view = Artifice.view(player);
		return view != null ? view : held;
	}

	/*
	 * Intentional skip: with Artifice on, number keys pick an Artifice slot and the vanilla selected
	 * slot must not change, so Inventory.setSelectedSlot is not called for that key press. Nothing
	 * half-way runs: the skip is the whole call, and any other key press still calls through.
	 */
	@WrapOperation(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;setSelectedSlot(I)V"))
	private void hh$hotbarKey(Inventory inventory, int slot, Operation<Void> original) {
		if (!ClientArtifice.handleHotbarKey(slot)) {
			original.call(inventory, slot);
		}
	}

	// --- Artifice item effects (recovery compass) ----------------------------------------------

	/*
	 * Compass effect clicks cancel at HEAD (never mid-method), so no other mod's injector in
	 * startAttack / continueAttack / startUseItem is left half-run.
	 */
	@Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
	private void hh$effectAttack(CallbackInfoReturnable<Boolean> cir) {
		if (ClientArtificeEffects.attack((Minecraft) (Object) this)) {
			cir.setReturnValue(false);
		}
	}

	/** Holding left click must not mine while the effect is active. */
	@Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
	private void hh$effectNoMining(boolean down, CallbackInfo ci) {
		if (ClientArtificeEffects.active((Minecraft) (Object) this)) {
			ci.cancel();
		}
	}

	@Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
	private void hh$effectUse(CallbackInfo ci) {
		if (ClientArtificeEffects.use((Minecraft) (Object) this)) {
			ci.cancel();
		}
	}

	/** Client-only glow on the entity the recovery compass has selected. */
	@Inject(method = "shouldEntityAppearGlowing", at = @At("RETURN"), cancellable = true)
	private void hh$compassGlow(Entity entity, CallbackInfoReturnable<Boolean> cir) {
		if (!cir.getReturnValueZ() && ClientArtificeEffects.isSelectedEntity(entity)) {
			cir.setReturnValue(true);
		}
	}
}

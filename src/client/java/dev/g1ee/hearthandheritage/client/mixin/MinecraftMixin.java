package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.ability.input.InputButton;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.client.timefreeze.ClientFreeze;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * While awakened, the hotbar and swap-offhand keys select awakening slots, and a click that the selected skill has a binding for goes to the skill instead of
 * vanilla, until it is released. Any other click behaves exactly as normal.
 */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Inject(method = "handleKeybinds", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$selectAwakeningSlot(CallbackInfo ci) {
		if (ClientFreeze.isSelfFrozen()) {
			KeyMapping.releaseAll(); // or everything pressed meanwhile would happen at once later
			ci.cancel();
			return;
		}
		ClientAbilities.handleSelectKeys((Minecraft) (Object) this);
	}

	@Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$skillAttack(CallbackInfoReturnable<Boolean> cir) {
		if (ClientAbilities.onPress(InputButton.ATTACK)) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$holdSkillAttack(boolean down, CallbackInfo ci) {
		if (ClientAbilities.isCaptured(InputButton.ATTACK)) {
			ci.cancel();
		}
	}

	@Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$skillUse(CallbackInfo ci) {
		if (ClientAbilities.onPress(InputButton.USE)) {
			ci.cancel();
		}
	}
}

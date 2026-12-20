package dev.g1ee.hearthandheritage.client.mixin;

import dev.g1ee.hearthandheritage.client.artifice.ClientTorsoPose;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Beacon halo: records the player model's body bend after animation (vanilla crouch, modded poses). */
@Mixin(PlayerModel.class)
abstract class PlayerModelTorsoMixin {
	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("RETURN"))
	private void hh$captureBodyBend(AvatarRenderState state, CallbackInfo ci) {
		ClientTorsoPose.bodyAnimated(state, ((PlayerModel) (Object) this).body);
	}
}

package dev.g1ee.hearthandheritage.client.mixin.sable;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import dev.g1ee.hearthandheritage.compat.SableSupport;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientSubLevel.class, remap = false)
abstract class ClientSubLevelMixin {
	/** Where it is seen on its way after a swap. */
	@ModifyReturnValue(method = "renderPose(F)Ldev/ryanhcode/sable/companion/math/Pose3dc;", at = @At("RETURN"))
	private Pose3dc hearthAndHeritage$flying(Pose3dc pose) {
		Vector3dc at = pose.position();
		Vec3 off = ClientFlight.displacement(((ClientSubLevel) (Object) this).getUniqueId(), new Vec3(at.x(), at.y(), at.z()));
		if (off.equals(Vec3.ZERO)) {
			return pose;
		}
		Pose3d seen = new Pose3d(pose);
		seen.position().add(off.x, off.y, off.z);
		return seen;
	}

	@WrapMethod(method = "renderPose()Ldev/ryanhcode/sable/companion/math/Pose3dc;")
	private Pose3dc hearthAndHeritage$flyingNow(Operation<Pose3dc> original) {
		return ClientFlight.isActive() ? ((ClientSubLevel) (Object) this).renderPose(Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true)) : original.call();
	}

	/** The client follows the server a little behind, so it would drift on for a moment. */
	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$standStill(CallbackInfo ci) {
		ClientSubLevel structure = (ClientSubLevel) (Object) this;
		if (SableSupport.isFrozen(structure)) {
			structure.updateLastPose();
			ci.cancel();
		}
	}
}

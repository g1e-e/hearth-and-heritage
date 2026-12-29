package dev.g1ee.hearthandheritage.test.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps closing a world from hanging the client GameTests. The client waits here for the server to run a task, but
 * Fabric's test framework makes the server wait for the client once it is done with its tasks for the tick. A client
 * that gets here after that never goes on. A real game has no such wait, so this is only needed in the tests.
 */
@Mixin(IntegratedServer.class)
abstract class IntegratedServerMixin {
	@WrapOperation(method = "halt", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/server/IntegratedServer;executeBlocking(Ljava/lang/Runnable;)V"))
	private void hearthAndHeritage$doNotWait(IntegratedServer server, Runnable task, Operation<Void> original) {
		server.execute(task);
	}
}

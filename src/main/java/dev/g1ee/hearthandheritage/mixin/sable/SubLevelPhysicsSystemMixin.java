package dev.g1ee.hearthandheritage.mixin.sable;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.g1ee.hearthandheritage.compat.SableSupport;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = SubLevelPhysicsSystem.class, remap = false)
abstract class SubLevelPhysicsSystemMixin {
	@Shadow
	@Final
	private ServerLevel level;

	@WrapOperation(method = "tickPipelinePhysics", at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;physicsTick(D)V"))
	private void hearthAndHeritage$holdFrozen(PhysicsPipeline pipeline, double time, Operation<Void> original) {
		SableSupport.physicsStep(level, pipeline, () -> original.call(pipeline, time));
	}

	@WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/api/block/BlockEntitySubLevelActor;sable$tick(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;)V"))
	private boolean hearthAndHeritage$skipFrozen(BlockEntitySubLevelActor actor, ServerSubLevel structure) {
		return !SableSupport.isFrozen(structure);
	}
}

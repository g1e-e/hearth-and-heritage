package dev.g1ee.hearthandheritage.mixin.timefreeze;

import dev.g1ee.hearthandheritage.timefreeze.HeldTime;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
	@Inject(method = "tick", at = @At("HEAD"))
	private void hearthAndHeritage$holdTime(BooleanSupplier haveTime, CallbackInfo ci) {
		ServerLevel level = (ServerLevel) (Object) this;
		TimeFreeze.beforeTick(level);
		HeldTime.beforeTick(level);
	}

	/** Ticks that were scheduled before time stopped are held back already; this is for ones scheduled for right now. */
	@Inject(method = "tickBlock", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$frozenBlock(BlockPos pos, Block type, CallbackInfo ci) {
		ServerLevel level = (ServerLevel) (Object) this;
		if (TimeFreeze.isFrozen(level, pos)) {
			level.scheduleTick(pos, type, 1);
			ci.cancel();
		}
	}

	@Inject(method = "tickFluid", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$frozenFluid(BlockPos pos, Fluid type, CallbackInfo ci) {
		ServerLevel level = (ServerLevel) (Object) this;
		if (TimeFreeze.isFrozen(level, pos)) {
			level.scheduleTick(pos, type, 1);
			ci.cancel();
		}
	}

	/** No snow piles up, no water freezes over, no cauldron fills. */
	@Inject(method = "tickPrecipitation", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$frozenWeather(BlockPos pos, CallbackInfo ci) {
		ServerLevel level = (ServerLevel) (Object) this;
		if (!TimeFreeze.boxes(level).isEmpty() && TimeFreeze.isFrozen(level, level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, pos).below())) {
			ci.cancel();
		}
	}

	/** Arrows and the like stop where the box begins. */
	@Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
	private void hearthAndHeritage$stopAtEdge(Entity entity, CallbackInfo ci) {
		if (TimeFreeze.stopAtEdge(entity)) {
			ci.cancel();
		}
	}
}

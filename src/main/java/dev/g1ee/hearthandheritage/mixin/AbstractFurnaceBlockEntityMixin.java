package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.ember.FireLighting;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets an Ember's flame keep a furnace burning for longer than vanilla can save and send to the screen (about 27
 * minutes): the rest waits here and refills the normal burn time as it goes down.
 */
@Mixin(AbstractFurnaceBlockEntity.class)
abstract class AbstractFurnaceBlockEntityMixin implements FireLighting.LongBurning {
	@Unique
	private static final String KEY = "hearth_and_heritage:more_lit_time";
	@Unique
	private static final int MAX_LIT_TIME = 32_000;

	@Shadow
	private int litTimeRemaining;
	@Shadow
	private int litTotalTime;
	@Unique
	private int hearthAndHeritage$moreLitTime;

	@Override
	public void hearthAndHeritage$burnFor(int ticks) {
		if (ticks <= (long) litTimeRemaining + hearthAndHeritage$moreLitTime) {
			return;
		}
		// Fuel burning for even longer already (from another mod) is not cut short.
		litTimeRemaining = Math.max(litTimeRemaining, Math.min(ticks, MAX_LIT_TIME));
		litTotalTime = litTimeRemaining;
		hearthAndHeritage$moreLitTime = Math.max(0, ticks - litTimeRemaining);
	}

	@Inject(method = "serverTick", at = @At("HEAD"))
	private static void hearthAndHeritage$refill(ServerLevel level, BlockPos pos, BlockState state, AbstractFurnaceBlockEntity entity, CallbackInfo ci) {
		AbstractFurnaceBlockEntityMixin self = (AbstractFurnaceBlockEntityMixin) (Object) entity;
		if (self.hearthAndHeritage$moreLitTime > 0 && self.litTimeRemaining < MAX_LIT_TIME) {
			int added = Math.min(self.hearthAndHeritage$moreLitTime, MAX_LIT_TIME - self.litTimeRemaining);
			self.litTimeRemaining += added;
			self.hearthAndHeritage$moreLitTime -= added;
		}
	}

	@Inject(method = "saveAdditional", at = @At("TAIL"))
	private void hearthAndHeritage$save(ValueOutput output, CallbackInfo ci) {
		if (hearthAndHeritage$moreLitTime > 0) {
			output.putInt(KEY, hearthAndHeritage$moreLitTime);
		}
	}

	@Inject(method = "loadAdditional", at = @At("TAIL"))
	private void hearthAndHeritage$load(ValueInput input, CallbackInfo ci) {
		hearthAndHeritage$moreLitTime = input.getIntOr(KEY, 0);
	}
}

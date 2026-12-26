package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.kindling.ArtifactPassive;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodConstants;

/** The World Heart's passive: hunger and saturation stay at their maximum, and food can still be eaten. */
final class NeverHungry implements ArtifactPassive {
	@Override
	public void tick(ServerPlayer player) {
		player.getFoodData().setFoodLevel(FoodConstants.MAX_FOOD);
		player.getFoodData().setSaturation(FoodConstants.MAX_SATURATION);
	}

	@Override
	public boolean canAlwaysEat() {
		return true;
	}
}

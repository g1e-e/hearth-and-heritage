package dev.g1ee.hearthandheritage.mixin.create;

import com.zurrtum.create.content.processing.burner.BlazeBurnerBlockEntity;
import com.zurrtum.create.content.processing.burner.BlazeBurnerBlockEntity.FuelType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = BlazeBurnerBlockEntity.class, remap = false)
public interface BlazeBurnerBlockEntityAccessor {
	@Accessor
	void setActiveFuel(FuelType fuel);

	@Accessor
	void setRemainingBurnTime(int ticks);
}

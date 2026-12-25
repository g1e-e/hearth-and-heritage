package dev.g1ee.hearthandheritage.mixin.create;

import com.zurrtum.create.content.trains.entity.CarriageContraption;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = CarriageContraption.class, remap = false)
public interface CarriageContraptionAccessor {
	@Accessor
	void setForwardControls(boolean controls);

	@Accessor
	void setBackwardControls(boolean controls);
}

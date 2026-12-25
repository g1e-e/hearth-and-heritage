package dev.g1ee.hearthandheritage.mixin.create;

import com.zurrtum.create.content.contraptions.ControlledContraptionEntity;
import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ControlledContraptionEntity.class, remap = false)
public interface ControlledContraptionEntityAccessor {
	@Accessor
	@Nullable BlockPos getControllerPos();

	@Accessor
	void setControllerPos(BlockPos pos);
}

package dev.g1ee.hearthandheritage.mixin.create;

import com.zurrtum.create.api.contraption.storage.fluid.MountedFluidStorage;
import com.zurrtum.create.api.contraption.storage.item.MountedItemStorage;
import com.zurrtum.create.content.contraptions.MountedStorageManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

@Mixin(value = MountedStorageManager.class, remap = false)
public interface MountedStorageManagerAccessor {
	@Accessor
	List<Container> getExternalHandlers();

	@Invoker
	void callReset();

	@Invoker("addStorage")
	void addItems(MountedItemStorage storage, BlockPos pos);

	@Invoker("addStorage")
	void addFluids(MountedFluidStorage storage, BlockPos pos);
}

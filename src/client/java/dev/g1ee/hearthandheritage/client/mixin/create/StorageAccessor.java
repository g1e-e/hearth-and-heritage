package dev.g1ee.hearthandheritage.client.mixin.create;

import com.zurrtum.create.client.flywheel.api.visual.Visual;
import com.zurrtum.create.client.flywheel.impl.visualization.storage.Storage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(value = Storage.class, remap = false)
public interface StorageAccessor<T> {
	/** By the block entity or entity that each belongs to. */
	@Accessor
	Map<T, Visual> getVisuals();
}

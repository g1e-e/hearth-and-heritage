package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.concurrent.atomic.AtomicBoolean;

@Mixin(SectionRenderDispatcher.RenderSection.CompileTask.class)
interface CompileTaskAccessor {
	@Accessor
	AtomicBoolean getIsCompleted();
}

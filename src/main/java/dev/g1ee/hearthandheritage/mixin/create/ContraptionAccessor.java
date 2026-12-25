package dev.g1ee.hearthandheritage.mixin.create;

import com.google.common.collect.Multimap;
import com.zurrtum.create.catnip.math.BlockFace;
import com.zurrtum.create.content.contraptions.Contraption;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;
import java.util.UUID;

@Mixin(value = Contraption.class, remap = false)
public interface ContraptionAccessor {
	@Accessor
	Map<BlockPos, CompoundTag> getUpdateTags();

	@Accessor
	Multimap<BlockPos, StructureBlockInfo> getCapturedMultiblocks();

	@Accessor
	Map<UUID, BlockFace> getStabilizedSubContraptions();
}

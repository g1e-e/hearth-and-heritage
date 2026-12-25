package dev.g1ee.hearthandheritage.compat;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Lists the mixins into another mod only when it is there. */
public final class CompatMixins implements IMixinConfigPlugin {
	private String mixinPackage = "";

	@Override
	public List<String> getMixins() {
		boolean client = mixinPackage.contains(".client.");
		if (mixinPackage.endsWith(".sable")) {
			return !Compat.SABLE ? List.of() : client ? List.of("ClientSubLevelMixin") : List.of("ServerSubLevelMixin", "SubLevelContainerMixin", "SubLevelPhysicsSystemMixin");
		}
		if (mixinPackage.endsWith(".sodium")) {
			return Compat.SODIUM ? List.of("LevelSliceMixin", "SodiumRenderSectionManagerAccessor", "SodiumRenderSectionMixin", "SodiumWorldRendererAccessor", "SodiumWorldRendererMixin") : List.of();
		}
		if (!Compat.CREATE) {
			return List.of();
		}
		return client
				? List.of("CompilationMixin", "ContraptionVisualMixin", "FrameUniformsMixin", "GlProgramMixin", "MaterialRenderStateMixin", "RailwayPacketsMixin", "StorageAccessor", "StorageMixin", "SuperByteBufferMixin", "UniformsMixin", "VisualizationHelperMixin", "VisualizationManagerImplMixin")
				: List.of("AbstractContraptionEntityMixin", "CarriageContraptionAccessor", "ContraptionAccessor", "ControlledContraptionEntityAccessor", "MountedStorageManagerAccessor", "TrainMixin");
	}

	@Override
	public void onLoad(String mixinPackage) {
		this.mixinPackage = mixinPackage;
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return true;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}

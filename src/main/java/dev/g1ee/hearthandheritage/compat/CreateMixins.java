package dev.g1ee.hearthandheritage.compat;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Lists the mixins into Create only when it is there. */
public final class CreateMixins implements IMixinConfigPlugin {
	/** Whether this is for the config with the client's mixins. */
	private boolean client;

	@Override
	public List<String> getMixins() {
		if (!Compat.CREATE) {
			return List.of();
		}
		return client
				? List.of("RailwayPacketsMixin", "StorageAccessor", "StorageMixin", "VisualizationManagerImplMixin")
				: List.of("AbstractContraptionEntityMixin", "CarriageContraptionAccessor", "ContraptionAccessor", "ControlledContraptionEntityAccessor", "MountedStorageManagerAccessor", "TrainMixin");
	}

	@Override
	public void onLoad(String mixinPackage) {
		client = mixinPackage.contains(".client.");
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

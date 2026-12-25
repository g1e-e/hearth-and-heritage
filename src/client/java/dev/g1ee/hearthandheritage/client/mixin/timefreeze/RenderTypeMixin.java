package dev.g1ee.hearthandheritage.client.mixin.timefreeze;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.MeshData;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenTextures;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Almost everything that is not terrain is drawn here. */
@Mixin(RenderType.class)
abstract class RenderTypeMixin {
	@WrapMethod(method = "draw")
	private void hearthAndHeritage$apart(MeshData mesh, Operation<Void> original) {
		FrozenTextures.draw(mesh, original::call);
	}

	@ModifyArg(method = "draw", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderPass;bindTexture(Ljava/lang/String;Lcom/mojang/blaze3d/textures/GpuTextureView;Lcom/mojang/blaze3d/textures/GpuSampler;)V"))
	private GpuTextureView hearthAndHeritage$frozenTexture(GpuTextureView texture) {
		return FrozenTextures.replace(texture);
	}
}

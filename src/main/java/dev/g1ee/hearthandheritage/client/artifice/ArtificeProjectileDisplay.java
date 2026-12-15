package dev.g1ee.hearthandheritage.client.artifice;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeThrown;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Client side of Artifice projectiles (arrows and thrown weapons such as the trident): when the
 * server says the projectile is a vanilla item fired or thrown through Artifice, it is drawn the
 * way a thrown item (snowball) is drawn, as that item, instead of the arrow / trident model.
 */
public final class ArtificeProjectileDisplay {
	private ArtificeProjectileDisplay() {
	}

	/** Implemented on ArrowRenderState and ThrownTridentRenderState. */
	public interface State {
		ItemStackRenderState hh$displayItem();

		boolean hh$hasDisplay();

		void hh$setHasDisplay(boolean has);
	}

	public static void extract(AbstractArrow arrow, EntityRenderState state) {
		State display = (State) state;
		ItemStack item = ((ArtificeThrown) arrow).hh$displayItem();
		display.hh$setHasDisplay(!item.isEmpty());
		if (!item.isEmpty()) {
			Minecraft.getInstance().getItemModelResolver().updateForNonLiving(display.hh$displayItem(), item, ItemDisplayContext.GROUND, arrow);
		}
	}

	/** Draws the display item; true when it replaced the normal model. */
	public static boolean submit(EntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
		State display = (State) state;
		if (!display.hh$hasDisplay()) {
			return false;
		}
		poseStack.pushPose();
		poseStack.mulPose(camera.orientation);
		display.hh$displayItem().submit(poseStack, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
		poseStack.popPose();
		return true;
	}
}

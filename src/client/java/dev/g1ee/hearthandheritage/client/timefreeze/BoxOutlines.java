package dev.g1ee.hearthandheritage.client.timefreeze;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.g1ee.hearthandheritage.compat.Compat;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;

/** Draws the cube in which time stands still, and the paler one that shows where it goes. */
public final class BoxOutlines {
	private static final int FROZEN = 0x7A2BE0;
	private static final int DESTINATION = 0xE4D4FF;
	/** The corners of each side, in order; the first is the one that faces whoever made the cube. See {@link FreezeBox#corners}. */
	private static final int[][] SIDES = {{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}};
	private static final int[][] EDGES = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};

	/** The sides, if they have to wait until a shader pack is done with the world. */
	private static @Nullable DrawableGizmoPrimitives later;

	private BoxOutlines() {
	}

	/** A shader pack would leave the sides out, or light them as if they were blocks in the dark. */
	public static void drawLater(CameraRenderState camera, Matrix4fc view) {
		DrawableGizmoPrimitives sides = later;
		later = null;
		if (sides == null || sides.isEmpty()) {
			return;
		}
		RenderSystem.getModelViewStack().pushMatrix().mul(view);
		MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
		sides.render(new PoseStack(), buffers, camera, view);
		buffers.endBatch();
		RenderSystem.getModelViewStack().popMatrix();
	}

	public static void draw() {
		later = Compat.IRIS && IrisSupport.shadersOn() ? new DrawableGizmoPrimitives() : null;
		for (ClientFreeze.Shown shown : ClientFreeze.shown()) {
			Minecraft minecraft = Minecraft.getInstance();
			boolean own = minecraft.player != null && shown.owner().equals(minecraft.player.getUUID()) && minecraft.options.getCameraType().isFirstPerson();
			// Right in front of the owner's eyes, the near side would tint the whole view.
			draw(shown.box(), FROZEN, 34, own && shown.destination() == null);
			if (shown.destination() != null) {
				draw(shown.destination(), DESTINATION, 22, own);
			}
		}
	}

	private static void draw(FreezeBox box, int color, int fill, boolean openInFront) {
		Vec3[] corners = box.corners();
		for (int i = openInFront ? 1 : 0; i < SIDES.length; i++) {
			int[] side = SIDES[i];
			if (later != null) {
				later.addQuad(corners[side[0]], corners[side[1]], corners[side[2]], corners[side[3]], ARGB.color(fill, color));
			} else {
				Gizmos.rect(corners[side[0]], corners[side[1]], corners[side[2]], corners[side[3]], GizmoStyle.fill(ARGB.color(fill, color)));
			}
		}
		for (int[] edge : EDGES) {
			Gizmos.line(corners[edge[0]], corners[edge[1]], ARGB.color(255, color), 4.0F);
			// Faintly through the ground, so that the whole cube can be made out.
			Gizmos.line(corners[edge[0]], corners[edge[1]], ARGB.color(90, color), 2.0F).setAlwaysOnTop();
		}
	}
}

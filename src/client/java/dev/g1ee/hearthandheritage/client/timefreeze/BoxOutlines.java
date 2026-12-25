package dev.g1ee.hearthandheritage.client.timefreeze;

import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

/** Draws the cube in which time stands still, and the paler one that shows where it goes. */
public final class BoxOutlines {
	private static final int FROZEN = 0x7A2BE0;
	private static final int DESTINATION = 0xE4D4FF;
	/** The corners of each side, in order; the first is the one that faces whoever made the cube. See {@link FreezeBox#corners}. */
	private static final int[][] SIDES = {{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}};
	private static final int[][] EDGES = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};

	private BoxOutlines() {
	}

	public static void draw() {
		for (ClientFreeze.Shown shown : ClientFreeze.shown()) {
			if (shown.flying()) {
				continue;
			}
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
			Gizmos.rect(corners[side[0]], corners[side[1]], corners[side[2]], corners[side[3]], GizmoStyle.fill(ARGB.color(fill, color)));
		}
		for (int[] edge : EDGES) {
			Gizmos.line(corners[edge[0]], corners[edge[1]], ARGB.color(255, color), 4.0F);
			// Faintly through the ground, so that the whole cube can be made out.
			Gizmos.line(corners[edge[0]], corners[edge[1]], ARGB.color(90, color), 2.0F).setAlwaysOnTop();
		}
	}
}

package dev.g1ee.hearthandheritage.client.artifice;

import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbitMath;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Client-side capture of each player's rendered torso transform, so the beacon halo centre can be
 * parented to the torso generically (modded poses included, no dependency on any other mod).
 * <ul>
 *   <li>A mixin records the renderer's rotation part (pose after setupRotations relative to the pose
 *       before it, which cancels the camera) for each player.</li>
 *   <li>A mixin records the body ModelPart pose (pivot x/y/z and xRot/yRot/zRot) after the player model
 *       is animated.</li>
 * </ul>
 * The torso transform is rotation part x model flip/scale/translate x body part transform, in the
 * player's own space (origin at the feet). Captures older than 250 ms are ignored; callers then use the
 * vanilla-computed fallback.
 */
public final class ClientTorsoPose {
	private static final long MAX_AGE_MS = 250L;

	private static final class Capture {
		Matrix4f rotation;
		long rotationTime;
		final float[] body = new float[6];
		boolean hasBody;
		long bodyTime;
	}

	private static final Int2ObjectMap<Capture> CAPTURES = new Int2ObjectOpenHashMap<>();

	private ClientTorsoPose() {
	}

	private static Capture capture(int id) {
		return CAPTURES.computeIfAbsent(id, k -> new Capture());
	}

	/** Mixin hook: the renderer is about to apply its rotations; returns a copy of the current pose matrix. */
	public static Matrix4f beforeRotations(Matrix4f pose) {
		return new Matrix4f(pose);
	}

	/** Mixin hook: the renderer's rotations are applied; records them relative to the pose before. */
	public static void afterRotations(AvatarRenderState state, Matrix4f before, Matrix4f after) {
		if (state == null || before == null) {
			return;
		}
		try {
			Matrix4f rel = new Matrix4f(before).invert().mul(after);
			Capture c = capture(state.id);
			c.rotation = rel;
			c.rotationTime = System.currentTimeMillis();
		} catch (RuntimeException ignored) {
			// never break rendering
		}
	}

	/** Mixin hook: the player model was animated; records the body part pose. */
	public static void bodyAnimated(AvatarRenderState state, ModelPart body) {
		if (state == null || body == null) {
			return;
		}
		Capture c = capture(state.id);
		c.body[0] = body.x;
		c.body[1] = body.y;
		c.body[2] = body.z;
		c.body[3] = body.xRot;
		c.body[4] = body.yRot;
		c.body[5] = body.zRot;
		c.hasBody = true;
		c.bodyTime = System.currentTimeMillis();
	}

	/** The captured torso transform of player {@code id} (player space, feet origin), or null if not fresh. */
	public static Matrix4f torso(int id) {
		Capture c = CAPTURES.get(id);
		long now = System.currentTimeMillis();
		if (c == null || c.rotation == null || now - c.rotationTime > MAX_AGE_MS) {
			return null;
		}
		Matrix4f m = new Matrix4f(c.rotation);
		BeaconOrbitMath.appendModelSpace(m);
		if (c.hasBody && now - c.bodyTime <= MAX_AGE_MS) {
			m.translate(c.body[0] / 16.0F, c.body[1] / 16.0F, c.body[2] / 16.0F);
			if (c.body[3] != 0.0F || c.body[4] != 0.0F || c.body[5] != 0.0F) {
				m.rotate(new Quaternionf().rotationZYX(c.body[5], c.body[4], c.body[3]));
			}
		}
		return m;
	}

	/** Transforms a torso-local point (blocks, model axes) by a torso transform. */
	public static Vec3 transform(Matrix4f torso, Vec3 local) {
		org.joml.Vector3f v = torso.transformPosition(new org.joml.Vector3f((float) local.x, (float) local.y, (float) local.z));
		return new Vec3(v.x, v.y, v.z);
	}

	public static void clear() {
		CAPTURES.clear();
	}
}

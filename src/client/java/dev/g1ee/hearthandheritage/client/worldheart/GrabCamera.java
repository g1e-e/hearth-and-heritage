package dev.g1ee.hearthandheritage.client.worldheart;

import dev.g1ee.hearthandheritage.client.ClientNet;
import dev.g1ee.hearthandheritage.client.ability.ClientAbilities;
import dev.g1ee.hearthandheritage.network.GrabCameraPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Tells the server where the first-person camera is, for aiming the World Heart's grab. */
public final class GrabCamera {
	private static final double SAME = 1.0E-3;

	/** The camera of the last frame, from the player's feet, or null when it was not in first person. */
	private static @Nullable Vec3 seen;
	private static @Nullable Vec3 sent;

	private GrabCamera() {
	}

	public static void init() {
		LevelRenderEvents.END_EXTRACTION.register(context -> {
			Minecraft client = Minecraft.getInstance();
			Camera camera = client.gameRenderer.getMainCamera();
			LocalPlayer player = client.player;
			seen = player == null || camera.isDetached() || camera.entity() != player ? null
					: camera.position().subtract(player.getPosition(context.deltaTracker().getGameTimeDeltaPartialTick(true)));
		});
		ClientTickEvents.END_CLIENT_TICK.register(GrabCamera::tick);
	}

	private static void tick(Minecraft client) {
		LocalPlayer player = client.player;
		if (player == null || ClientAbilities.awakening() == null) {
			sent = null;
			return;
		}
		Vec3 offset = seen != null ? seen : player.getEyePosition().subtract(player.position());
		if (sent == null || sent.distanceToSqr(offset) > SAME * SAME) {
			sent = offset;
			ClientNet.send(new GrabCameraPayload(offset));
		}
	}
}

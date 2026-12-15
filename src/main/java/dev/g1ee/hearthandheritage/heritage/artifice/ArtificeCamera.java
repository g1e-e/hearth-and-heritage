package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Validates a client-sent camera (eye + look). The server only checks it is near the player. */
final class ArtificeCamera {
	private ArtificeCamera() {
	}

	/** The client's eye when finite and within {@link RecoveryCompassEffect#CLIENT_HIT_MARGIN} of the server eye, else the server eye. */
	static Vec3 eye(ServerPlayer player, Vec3 clientEye) {
		Vec3 server = player.getEyePosition();
		if (clientEye == null || !finite(clientEye)) {
			return server;
		}
		double margin = RecoveryCompassEffect.CLIENT_HIT_MARGIN;
		return server.distanceToSqr(clientEye) <= margin * margin ? clientEye : server;
	}

	/** The client's look direction, normalized, or the server's view vector when invalid. */
	static Vec3 look(ServerPlayer player, Vec3 clientLook) {
		if (clientLook == null || !finite(clientLook) || clientLook.lengthSqr() < 1.0E-6) {
			return player.getViewVector(1.0F);
		}
		return clientLook.normalize();
	}

	private static boolean finite(Vec3 vec) {
		return Double.isFinite(vec.x) && Double.isFinite(vec.y) && Double.isFinite(vec.z);
	}
}

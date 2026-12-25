package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.ability.input.HeldAction;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import dev.g1ee.hearthandheritage.network.GrabCameraPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Starts, runs and ends {@link Grab}s, with their size, sounds and heartbeat. */
public final class GrabServer {
	/** The sizes scrolling goes through: how far the pull reaches, in blocks. */
	private static final double[] SIZES = {2.0, 3.0, 5.0, 8.0, 12.0, 16.0, 20.0, 26.0, 32.0};
	private static final int DEFAULT_SIZE = 3;
	private static final int SLOWEST_BEAT = 22;
	private static final int FASTEST_BEAT = 12;

	private static final Map<UUID, Held> HELD = new HashMap<>();
	private static final List<Grab> SETTLING = new ArrayList<>();
	/** The size each player last used, until the server stops. */
	private static final Map<UUID, Integer> LAST_SIZE = new HashMap<>();

	/** Where each player's first-person camera is, from their feet, as their game told. */
	private static final Map<UUID, Vec3> CAMERA = new HashMap<>();
	/** How far that may be from their eyes, for a player of normal size. */
	private static final double MAX_CAMERA_OFFSET = 2.0;

	private static final class Held {
		final Grab grab;
		int nextBeat;

		Held(Grab grab) {
			this.grab = grab;
		}
	}

	static final HeldAction ACTION = new HeldAction() {
		@Override
		public boolean start(ServerPlayer player) {
			return GrabServer.start(player);
		}

		@Override
		public boolean tick(ServerPlayer player, int heldTicks) {
			return GrabServer.tick(player, heldTicks);
		}

		@Override
		public void scroll(ServerPlayer player, int direction) {
			GrabServer.scroll(player, direction);
		}

		@Override
		public void end(ServerPlayer player) {
			release(player);
		}
	};

	private GrabServer() {
	}

	static void init() {
		ModNetworking.receive(GrabCameraPayload.TYPE, (player, payload) -> CAMERA.put(player.getUUID(), payload.offset()));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> CAMERA.remove(handler.player.getUUID()));
		ServerTickEvents.END_SERVER_TICK.register(server -> SETTLING.removeIf(grab -> !grab.settle()));
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			HELD.values().forEach(held -> held.grab.finish());
			SETTLING.forEach(Grab::finish);
			HELD.clear();
			SETTLING.clear();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			LAST_SIZE.clear();
			CAMERA.clear();
		});
	}

	/** How many blocks the player's current grab holds, or -1 when they are not holding one. */
	public static int heldBlocks(ServerPlayer player) {
		Held held = HELD.get(player.getUUID());
		return held == null ? -1 : held.grab.heldBlocks();
	}

	/** Where the center of the player's grab is, or null when they are not holding one. */
	public static @Nullable Vec3 center(ServerPlayer player) {
		Held held = HELD.get(player.getUUID());
		return held == null ? null : held.grab.center();
	}

	/**
	 * Where the player looks from. Mods can move the camera, for a pose or a body of another size, so this is
	 * where their own game has it, as long as that is near their eyes.
	 */
	public static Vec3 eye(ServerPlayer player) {
		Vec3 eye = player.getEyePosition();
		Vec3 offset = CAMERA.get(player.getUUID());
		if (offset == null) {
			return eye;
		}
		Vec3 camera = player.position().add(offset);
		return camera.distanceTo(eye) <= MAX_CAMERA_OFFSET * Math.max(1.0, player.getScale()) ? camera : eye;
	}

	private static double size(int index) {
		return Math.min(SIZES[index], HearthConfig.grab().maxPullRadius);
	}

	private static int sizeIndex(ServerPlayer player) {
		return LAST_SIZE.getOrDefault(player.getUUID(), DEFAULT_SIZE);
	}

	private static boolean start(ServerPlayer player) {
		if (!player.mayBuild()) {
			return false;
		}
		Grab grab = new Grab(player, eye(player), size(sizeIndex(player)), HearthConfig.grab());
		HELD.put(player.getUUID(), new Held(grab));
		Vec3 at = grab.center();
		player.level().playSound(null, at.x, at.y, at.z, SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 1.0F, 0.6F);
		return true;
	}

	private static boolean tick(ServerPlayer player, int heldTicks) {
		Held held = HELD.get(player.getUUID());
		if (held == null || held.grab.level() != player.level()) {
			return false;
		}
		if (heldTicks > 0) {
			held.grab.tick(eye(player));
			effects(player, held, heldTicks);
		}
		return true;
	}

	private static void scroll(ServerPlayer player, int direction) {
		Held held = HELD.get(player.getUUID());
		if (held == null) {
			return;
		}
		int index = Math.clamp(sizeIndex(player) + direction, 0, SIZES.length - 1);
		while (index > 0 && SIZES[index - 1] >= HearthConfig.grab().maxPullRadius) {
			index--;
		}
		LAST_SIZE.put(player.getUUID(), index);
		held.grab.setRadius(size(index));
		player.sendOverlayMessage(Component.translatable("skill.hearth_and_heritage.world_heart.size", Math.round(size(index)), held.grab.maxBlocks()));
	}

	private static void release(ServerPlayer player) {
		Held held = HELD.remove(player.getUUID());
		if (held != null) {
			SETTLING.add(held.grab);
		}
	}

	/** A heartbeat that quickens as it fills up, and the ground breaking at the center. */
	private static void effects(ServerPlayer player, Held held, int heldTicks) {
		Grab grab = held.grab;
		ServerLevel level = grab.level();
		Vec3 center = grab.center();
		if (heldTicks >= held.nextBeat) {
			float full = Math.min(1.0F, (float) grab.heldBlocks() / grab.maxBlocks());
			held.nextBeat = heldTicks + Math.round(Mth.lerp(full, SLOWEST_BEAT, FASTEST_BEAT));
			level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS,
					0.6F + 0.4F * full, 0.8F + 0.2F * full);
		}
		if (grab.speed() > 0.5) {
			BlockState material = grab.material();
			int count = (int) Math.min(40.0, 2.0 + grab.speed() / 3.0);
			if (!material.isAir()) {
				level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, material), true, false, center.x, center.y, center.z, count, 1.0, 1.0, 1.0, 0.1);
				if (heldTicks % 4 == 0) {
					level.playSound(null, center.x, center.y, center.z, material.getSoundType().getBreakSound(), SoundSource.PLAYERS,
							(float) Math.min(3.0, 0.4 + grab.speed() / 40.0), 0.6F);
				}
			}
		}
	}
}

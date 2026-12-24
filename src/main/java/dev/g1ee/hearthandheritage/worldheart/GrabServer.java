package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.ability.input.HeldAction;
import dev.g1ee.hearthandheritage.compat.MovingBlocks;
import dev.g1ee.hearthandheritage.config.HearthConfig;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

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
	private static final int FASTEST_BEAT = 2;

	private static final Map<UUID, Held> HELD = new HashMap<>();
	private static final List<Grab> SETTLING = new ArrayList<>();
	/** The size each player last used, until the server stops. */
	private static final Map<UUID, Integer> LAST_SIZE = new HashMap<>();

	/** Where grabs have put terrain, so building with several of them does not dig up the earlier ones. Not saved. */
	private static final Map<ServerLevel, LongSet> SHAPED = new HashMap<>();
	private static final int MAX_SHAPED = 1_000_000;

	private static final class Held {
		final Grab grab;
		int nextBeat;
		boolean launched;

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
		ServerTickEvents.END_SERVER_TICK.register(server -> SETTLING.removeIf(grab -> !grab.settle()));
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			HELD.values().forEach(held -> held.grab.finish());
			SETTLING.forEach(Grab::finish);
			HELD.clear();
			SETTLING.clear();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			LAST_SIZE.clear();
			SHAPED.clear();
		});
	}

	/** How many blocks the player's current grab has moved, or -1 when they are not holding one. */
	public static int blocksMoved(ServerPlayer player) {
		Held held = HELD.get(player.getUUID());
		return held == null ? -1 : held.grab.placedBlocks();
	}

	/** How far from the player their grab is being held, or -1 when they are not holding one. */
	public static double distance(ServerPlayer player) {
		Held held = HELD.get(player.getUUID());
		return held == null ? -1.0 : held.grab.distance();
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
		GrabSettings settings = HearthConfig.grab();
		ServerLevel level = player.level();
		Vec3 eye = player.getEyePosition();
		Vec3 end = eye.add(player.getLookAngle().scale(settings.grabRange));
		BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
		boolean missed = hit.getType() == HitResult.Type.MISS;
		Vec3 at = missed ? end : MovingBlocks.toWorld(level, hit.getLocation());
		BlockState state = missed ? null : level.getBlockState(hit.getBlockPos());
		BlockPos pos = missed ? null : MovingBlocks.toWorld(level, hit.getBlockPos());
		MovingBlocks.Found moving = MovingBlocks.clip(level, eye, at);
		if (moving != null) {
			at = moving.at();
			state = moving.state();
			pos = BlockPos.containing(at);
		} else if (missed) {
			return false;
		}
		if (Ground.isImmovable(state) || !level.mayInteract(player, pos)) {
			player.sendOverlayMessage(Component.translatable("skill.hearth_and_heritage.world_heart.immovable"));
			return false;
		}
		LongSet shaped = SHAPED.computeIfAbsent(level, l -> new LongOpenHashSet());
		if (shaped.size() > MAX_SHAPED) {
			shaped.clear();
		}
		HELD.put(player.getUUID(), new Held(new Grab(player, at, pos, size(sizeIndex(player)), settings, shaped)));
		level.playSound(null, pos, state.getSoundType().getBreakSound(), SoundSource.PLAYERS, 1.0F, 0.6F);
		return true;
	}

	private static boolean tick(ServerPlayer player, int heldTicks) {
		Held held = HELD.get(player.getUUID());
		if (held == null || held.grab.level() != player.level()) {
			return false;
		}
		if (heldTicks > 0) {
			held.grab.tick();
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
		player.sendOverlayMessage(Component.translatable("skill.hearth_and_heritage.world_heart.size", Math.round(size(index))));
	}

	private static void release(ServerPlayer player) {
		Held held = HELD.remove(player.getUUID());
		if (held != null) {
			SETTLING.add(held.grab);
		}
	}

	/** A heartbeat that quickens until the terrain launches, and the ground breaking at the tip. */
	private static void effects(ServerPlayer player, Held held, int heldTicks) {
		Grab grab = held.grab;
		ServerLevel level = grab.level();
		Vec3 tip = grab.tip();
		float progress = Math.min(1.0F, (float) (heldTicks / (HearthConfig.grab().launchSeconds * 20.0)));
		if (heldTicks >= held.nextBeat && progress < 1.0F) {
			held.nextBeat = heldTicks + Math.round(Mth.lerp(progress, SLOWEST_BEAT, FASTEST_BEAT));
			level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS,
					0.6F + progress, 0.8F + 0.5F * progress);
		}
		if (!held.launched && progress >= 0.85F) {
			held.launched = true;
			level.playSound(null, tip.x, tip.y, tip.z, SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 4.0F, 0.5F);
		}
		if (grab.speed() > 0.5) {
			BlockState material = grab.material();
			int count = (int) Math.min(40.0, 2.0 + grab.speed() / 3.0);
			if (!material.isAir()) {
				level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, material), true, false, tip.x, tip.y, tip.z, count, 1.0, 1.0, 1.0, 0.1);
				if (heldTicks % 4 == 0) {
					level.playSound(null, tip.x, tip.y, tip.z, material.getSoundType().getBreakSound(), SoundSource.PLAYERS,
							(float) Math.min(3.0, 0.4 + grab.speed() / 40.0), 0.6F);
				}
			}
		}
	}
}

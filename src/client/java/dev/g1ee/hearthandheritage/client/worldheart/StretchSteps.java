package dev.g1ee.hearthandheritage.client.worldheart;

import dev.g1ee.hearthandheritage.compat.MovingBlocks;
import dev.g1ee.hearthandheritage.network.ContraptionBlocksTakenPayload;
import dev.g1ee.hearthandheritage.network.GrabStepsPayload;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows a World Heart stretch growing block by block. The server changes many blocks at once, twenty times a second at
 * most; here they snap into place one after the other in between, in the order the server gave them.
 */
public final class StretchSteps {
	/** Blocks touching the player are there right away, or they would stand on nothing. */
	private static final double PLAYER_ROOM = 0.5;
	/** The update for a block should come right after its step. After this long it is not waited for any more. */
	private static final int FORGET_TICKS = 10;

	private static final class Step {
		/** How long to wait once the update is there. */
		final double wait;
		final int since;
		double due;
		@Nullable BlockState state;
		@Nullable ClientboundBlockEntityDataPacket data;

		Step(double wait, int since) {
			this.wait = wait;
			this.since = since;
		}
	}

	private static final Long2ObjectLinkedOpenHashMap<Step> STEPS = new Long2ObjectLinkedOpenHashMap<>();
	private static @Nullable ClientLevel level;
	private static int ticks;
	private static double now;

	private StretchSteps() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(GrabStepsPayload.TYPE, (payload, context) -> receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ContraptionBlocksTakenPayload.TYPE,
				(payload, context) -> MovingBlocks.taken(context.player().level().getEntity(payload.entity()), payload.blocks()));
		ClientTickEvents.END_CLIENT_TICK.register(StretchSteps::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> STEPS.clear());
		LevelRenderEvents.END_EXTRACTION.register(context -> {
			now = Math.max(now, ticks + context.deltaTracker().getGameTimeDeltaPartialTick(false));
			show();
		});
	}

	/** How many blocks still have to show up. */
	public static int count() {
		return STEPS.size();
	}

	private static void receive(GrabStepsPayload payload) {
		ClientLevel current = Minecraft.getInstance().level;
		if (current != level) {
			STEPS.clear();
			level = current;
		}
		for (int i = 0; i < payload.places().length; i++) {
			BlockPos pos = payload.place(i);
			Step before = STEPS.remove(pos.asLong());
			if (before != null) {
				apply(pos, before);
			}
			STEPS.put(pos.asLong(), new Step((payload.when()[i] & 0xFF) / 256.0 * payload.ticks(), ticks));
		}
	}

	private static void tick(Minecraft client) {
		if (client.level != level) {
			STEPS.clear();
			level = client.level;
		}
		if (level == null || client.isPaused()) {
			return;
		}
		ticks++;
		now = Math.max(now, ticks);
		show();
		STEPS.values().removeIf(step -> step.state == null && ticks - step.since > FORGET_TICKS);
	}

	private static void show() {
		if (STEPS.isEmpty() || level == null) {
			return;
		}
		List<Long> due = new ArrayList<>();
		STEPS.forEach((pos, step) -> {
			if (step.state != null && step.due <= now) {
				due.add(pos);
			}
		});
		for (long pos : due) {
			apply(BlockPos.of(pos), STEPS.remove(pos));
		}
	}

	/** The step must not be in {@link #STEPS} any more. */
	private static void apply(BlockPos pos, Step step) {
		if (step.state == null || level == null) {
			return;
		}
		level.setServerVerifiedBlockState(pos, step.state, Block.UPDATE_ALL | Block.UPDATE_KNOWN_SHAPE);
		if (step.data != null && Minecraft.getInstance().getConnection() != null) {
			Minecraft.getInstance().getConnection().handleBlockEntityData(step.data);
		}
	}

	/** Whether this update from the server has to wait for its turn. */
	public static boolean holdBack(BlockPos pos, BlockState state) {
		Step step = STEPS.get(pos.asLong());
		if (step == null) {
			return false;
		}
		Player player = Minecraft.getInstance().player;
		if (step.wait <= 0.0 || player != null && player.getBoundingBox().inflate(PLAYER_ROOM).intersects(new AABB(pos))) {
			STEPS.remove(pos.asLong());
			return false;
		}
		if (step.state == null) {
			step.due = ticks + step.wait;
		}
		step.state = state;
		return true;
	}

	public static boolean holdBack(ClientboundBlockEntityDataPacket packet) {
		Step step = STEPS.get(packet.getPos().asLong());
		if (step == null || step.state == null) {
			return false;
		}
		step.data = packet;
		return true;
	}
}

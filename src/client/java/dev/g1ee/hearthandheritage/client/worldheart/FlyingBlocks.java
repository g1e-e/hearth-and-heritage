package dev.g1ee.hearthandheritage.client.worldheart;

import dev.g1ee.hearthandheritage.network.GrabMovesPayload;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Shows the blocks a World Heart grab moves on their way. The server has already put each one in its new
 * place, but here that place stays as it was until the block has flown there.
 */
public final class FlyingBlocks {
	/** More than this at once just appear in their new place. */
	private static final int MAX_FLIGHTS = 6000;
	/** Blocks this close to the player are there right away, or they would stand on nothing. */
	private static final double PLAYER_ROOM = 2.5;
	/** After landing a block is still drawn for a moment, until the world is drawn with it. */
	private static final int LINGER_TICKS = 3;
	/** What was lifted off is forgotten if nothing is heard of its grab for this long. */
	private static final int FORGET_TICKS = 40;

	/** By where they are going. */
	private static final Long2ObjectOpenHashMap<FlyingBlock> LANDING = new Long2ObjectOpenHashMap<>();
	/** By where they were taken from. They have nowhere to go yet and circle the center. */
	private static final Long2ObjectOpenHashMap<FlyingBlock> LIFTED = new Long2ObjectOpenHashMap<>();
	private static final List<FlyingBlock> LANDED = new ArrayList<>();
	private static @Nullable ClientLevel level;
	private static int ticks;

	private FlyingBlocks() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(GrabMovesPayload.TYPE, (payload, context) -> receive(payload));
		ClientTickEvents.END_CLIENT_TICK.register(FlyingBlocks::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
		LevelRenderEvents.END_EXTRACTION.register(FlyingBlockRenderer::extract);
		LevelRenderEvents.COLLECT_SUBMITS.register(FlyingBlockRenderer::submit);
	}

	/** How many blocks are in the air right now. */
	public static int count() {
		return LANDING.size() + LIFTED.size();
	}

	static int ticks() {
		return ticks;
	}

	/** Everything to draw, in a list of its own. */
	static List<FlyingBlock> all() {
		List<FlyingBlock> all = new ArrayList<>(LANDING.size() + LIFTED.size() + LANDED.size());
		all.addAll(LANDING.values());
		all.addAll(LIFTED.values());
		all.addAll(LANDED);
		return all;
	}

	private static void clear() {
		LANDING.clear();
		LIFTED.clear();
		LANDED.clear();
	}

	private static void receive(GrabMovesPayload payload) {
		ClientLevel now = Minecraft.getInstance().level;
		if (now == null) {
			return;
		}
		if (now != level) {
			clear();
			level = now;
		}
		// First everything leaves, then it gets its new place: a place can be left and taken in the same tick.
		List<FlyingBlock> moving = new ArrayList<>(payload.moves().size());
		for (GrabMovesPayload.Move move : payload.moves()) {
			moving.add(takeOff(move.from(), move.state()));
		}
		for (int i = 0; i < moving.size(); i++) {
			GrabMovesPayload.Move move = payload.moves().get(i);
			FlyingBlock block = moving.get(i);
			LANDING.remove(move.to().asLong());
			if (block != null) {
				block.flyTo(move.to(), ticks);
				LANDING.put(move.to().asLong(), block);
			}
		}
		Set<FlyingBlock> stillLifted = new HashSet<>();
		for (GrabMovesPayload.Lift lift : payload.lifted()) {
			FlyingBlock block = LIFTED.get(lift.from().asLong());
			if (block == null) {
				block = takeOff(lift.from(), lift.state());
			}
			if (block != null) {
				block.circle(payload.grab());
				LIFTED.put(lift.from().asLong(), block);
				stillLifted.add(block);
			}
		}
		for (FlyingBlock block : LIFTED.values()) {
			if (block.grab() == payload.grab()) {
				block.follow(payload.center(), payload.size(), ticks);
			}
		}
		if (payload.done()) {
			LIFTED.values().removeIf(block -> block.grab() == payload.grab() && !stillLifted.contains(block));
		}
	}

	/** The block that was here or on its way here, or null when there are too many already. */
	private static @Nullable FlyingBlock takeOff(BlockPos from, BlockState state) {
		FlyingBlock block = LIFTED.get(from.asLong());
		if (block != null && block.state().is(state.getBlock())) {
			LIFTED.remove(from.asLong());
		} else {
			block = LANDING.remove(from.asLong());
		}
		if (block != null) {
			block.become(state);
			return block;
		}
		return count() >= MAX_FLIGHTS || level == null ? null : new FlyingBlock(level, from, state, ticks);
	}

	private static void tick(Minecraft client) {
		if (client.level != level) {
			clear();
			level = client.level;
		}
		if (level == null || client.isPaused()) {
			return;
		}
		ticks++;
		LANDED.removeIf(block -> ticks - block.landedAt() > LINGER_TICKS);
		LIFTED.values().removeIf(block -> ticks - block.lastFollowed() > FORGET_TICKS);
		List<FlyingBlock> arrived = new ArrayList<>();
		LANDING.values().removeIf(block -> block.hasArrived(ticks) && arrived.add(block));
		arrived.forEach(FlyingBlocks::land);
		LANDING.values().forEach(block -> block.tick(level, ticks));
		LIFTED.values().forEach(block -> block.tick(level, ticks));
	}

	/** Lets the world have the block. It must not be in {@link #LANDING} any more. */
	private static void land(FlyingBlock block) {
		BlockState there = block.heldBackState();
		BlockPos to = block.to();
		if (there == null || to == null || level == null) {
			return;
		}
		level.setServerVerifiedBlockState(to, there, Block.UPDATE_ALL | Block.UPDATE_KNOWN_SHAPE);
		ClientboundBlockEntityDataPacket data = block.heldBackData();
		if (data != null && Minecraft.getInstance().getConnection() != null) {
			Minecraft.getInstance().getConnection().handleBlockEntityData(data);
		}
		block.landed(ticks);
		LANDED.add(block);
	}

	/** Whether this update from the server has to wait for the block to get there. */
	public static boolean holdBack(BlockPos pos, BlockState state) {
		FlyingBlock block = LANDING.get(pos.asLong());
		if (block == null) {
			return false;
		}
		Vec3 player = Minecraft.getInstance().player == null ? Vec3.ZERO : Minecraft.getInstance().player.position();
		if (!state.is(block.state().getBlock()) || Vec3.atBottomCenterOf(pos).distanceToSqr(player) < PLAYER_ROOM * PLAYER_ROOM) {
			LANDING.remove(pos.asLong());
			return false;
		}
		block.holdBack(state);
		return true;
	}

	public static boolean holdBack(ClientboundBlockEntityDataPacket packet) {
		FlyingBlock block = LANDING.get(packet.getPos().asLong());
		if (block == null || block.heldBackState() == null) {
			return false;
		}
		block.holdBack(packet);
		return true;
	}
}

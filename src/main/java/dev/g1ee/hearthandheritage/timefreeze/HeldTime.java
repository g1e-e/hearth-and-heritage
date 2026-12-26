package dev.g1ee.hearthandheritage.timefreeze;

import dev.g1ee.hearthandheritage.mixin.timefreeze.LevelTicksAccessor;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * What would have happened to frozen blocks on the server, kept for when time goes on: scheduled ticks
 * (repeaters, flowing water, falling sand) wait with the same delay left, and word that a neighbour changed
 * is passed on later.
 */
public final class HeldTime {
	private record NeighborUpdate(BlockPos pos, Block changed) {
	}

	private static final Map<ServerLevel, Set<NeighborUpdate>> UPDATES = new IdentityHashMap<>();

	private HeldTime() {
	}

	/** Before the level ticks: time moves on by one tick, and so does every scheduled tick that is frozen. */
	public static void beforeTick(ServerLevel level) {
		FrozenBoxes boxes = TimeFreeze.boxes(level);
		if (boxes.isEmpty()) {
			if (!UPDATES.isEmpty()) {
				release(level);
			}
			return;
		}
		if (level.tickRateManager().runsNormally()) {
			LongSet chunks = new LongOpenHashSet();
			for (FreezeBox box : boxes.all().values()) {
				forEachChunk(box.bounds(), chunks);
			}
			boxes.anchors().forEach(pos -> chunks.add(ChunkPos.pack(BlockPos.of(pos))));
			TimeFreeze.SUPPORT.forEach(support -> support.forEachChunk(level, boxes, chunk -> chunks.add(chunk.pack())));
			for (long chunk : chunks) {
				postpone(level, level.getBlockTicks(), chunk);
				postpone(level, level.getFluidTicks(), chunk);
			}
		}
		release(level);
	}

	private static void forEachChunk(AABB area, LongSet chunks) {
		for (int x = SectionPos.blockToSectionCoord(Mth.floor(area.minX)); x <= SectionPos.blockToSectionCoord(Mth.floor(area.maxX)); x++) {
			for (int z = SectionPos.blockToSectionCoord(Mth.floor(area.minZ)); z <= SectionPos.blockToSectionCoord(Mth.floor(area.maxZ)); z++) {
				chunks.add(ChunkPos.pack(x, z));
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static <T> LevelChunkTicks<T> container(LevelTicks<T> ticks, long chunk) {
		return ((LevelTicksAccessor<T>) ticks).hearthAndHeritage$allContainers().get(chunk);
	}

	private static <T> void postpone(ServerLevel level, LevelTicks<T> ticks, long chunk) {
		LevelChunkTicks<T> container = container(ticks, chunk);
		if (container == null || container.count() == 0) {
			return;
		}
		for (ScheduledTick<T> tick : lift(container, pos -> TimeFreeze.isFrozen(level, pos))) {
			container.schedule(new ScheduledTick<>(tick.type(), tick.pos(), tick.triggerTick() + 1, tick.priority(), tick.subTickOrder()));
		}
	}

	private static <T> List<ScheduledTick<T>> lift(LevelChunkTicks<T> container, java.util.function.Predicate<BlockPos> which) {
		List<ScheduledTick<T>> lifted = new ArrayList<>();
		container.removeIf(tick -> {
			if (which.test(tick.pos())) {
				lifted.add(tick);
				return true;
			}
			return false;
		});
		return lifted;
	}

	/** Remembers that a frozen block's neighbour changed. */
	public static void postpone(ServerLevel level, BlockPos pos, Block changed) {
		UPDATES.computeIfAbsent(level, l -> new LinkedHashSet<>()).add(new NeighborUpdate(pos.immutable(), changed));
	}

	/** Passes on what was held back for blocks that are not frozen any more. */
	public static void release(ServerLevel level) {
		Set<NeighborUpdate> updates = UPDATES.get(level);
		if (updates == null) {
			return;
		}
		List<NeighborUpdate> due = updates.stream().filter(update -> !TimeFreeze.isFrozen(level, update.pos)).toList();
		due.forEach(updates::remove);
		if (updates.isEmpty()) {
			UPDATES.remove(level);
		}
		for (NeighborUpdate update : due) {
			if (level.isLoaded(update.pos)) {
				level.neighborChanged(update.pos, update.changed, null);
			}
		}
	}

	/** Blocks trade places, and what is held for them goes along. */
	static void move(ServerLevel level, List<AABB> places, UnaryOperator<BlockPos> moved) {
		LongSet chunks = new LongOpenHashSet();
		places.forEach(place -> forEachChunk(place, chunks));
		List<Runnable> back = new ArrayList<>();
		for (long chunk : chunks) {
			move(level.getBlockTicks(), chunk, moved, back);
			move(level.getFluidTicks(), chunk, moved, back);
		}
		back.forEach(Runnable::run);
		Set<NeighborUpdate> updates = UPDATES.get(level);
		if (updates != null) {
			List<NeighborUpdate> old = List.copyOf(updates);
			updates.clear();
			for (NeighborUpdate update : old) {
				BlockPos to = moved.apply(update.pos);
				updates.add(to == null ? update : new NeighborUpdate(to, update.changed));
			}
		}
	}

	private static <T> void move(LevelTicks<T> ticks, long chunk, UnaryOperator<BlockPos> moved, List<Runnable> back) {
		LevelChunkTicks<T> container = container(ticks, chunk);
		if (container == null || container.count() == 0) {
			return;
		}
		for (ScheduledTick<T> tick : lift(container, pos -> moved.apply(pos) != null)) {
			back.add(() -> ticks.schedule(new ScheduledTick<>(tick.type(), moved.apply(tick.pos()), tick.triggerTick(), tick.priority(), tick.subTickOrder())));
		}
	}
}

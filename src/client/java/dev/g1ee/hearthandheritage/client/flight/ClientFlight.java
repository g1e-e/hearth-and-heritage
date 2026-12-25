package dev.g1ee.hearthandheritage.client.flight;

import com.mojang.logging.LogUtils;
import dev.g1ee.hearthandheritage.client.mixin.timefreeze.LevelRendererAccessor;
import dev.g1ee.hearthandheritage.client.mixin.timefreeze.ViewAreaAccessor;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenFlywheel;
import dev.g1ee.hearthandheritage.client.timefreeze.FrozenVisuals;
import dev.g1ee.hearthandheritage.compat.Compat;
import dev.g1ee.hearthandheritage.network.FlightPayload;
import dev.g1ee.hearthandheritage.network.SwappedPayload;
import dev.g1ee.hearthandheritage.timefreeze.BoxSwap;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Shows everything that a swap moves on its way. By the time the client hears of a swap, all of it is in its
 * new place already. So the blocks there are left out of the terrain until they have arrived, and until then
 * they are drawn as {@link FlyingBlocks}. Entities and the like are just drawn somewhere else.
 */
public final class ClientFlight {
	private static final Logger LOGGER = LogUtils.getLogger();
	/** How long to wait at most for the news, and for the terrain to be made again, in ticks. */
	private static final int PATIENCE = 60;
	private static final int TERRAIN_PATIENCE = 12;

	private enum Stage {
		/** The swap has been announced. The terrain stays as it is. */
		ANNOUNCED,
		/** Everything has moved. The flying blocks are being made. */
		MAKING,
		/** The terrain is being made without the blocks, which hang in their old places. */
		CLEARING,
		FLYING,
		/** The terrain is being made with the blocks, which hang in their new places. */
		LANDED
	}

	private static final class Going {
		final FlightPayload payload;
		final Flight flight;
		Stage stage = Stage.ANNOUNCED;
		double since;
		int quietFrames;
		/** The sections that are being made again. */
		LongSet terrain = LongSets.emptySet();
		boolean refreshed;
		/** Parts of the terrain around where only the light has changed. */
		final LongSet lightLater = new LongOpenHashSet();
		LongSet added = LongSets.emptySet();
		Map<Integer, Vec3> entities = Map.of();
		Map<UUID, Vec3> structures = Map.of();
		/** Where each block came from, by its new place. */
		@Nullable Long2LongMap moves;
		final LightBefore light;
		List<BlockPos> blockEntities = List.of();
		@Nullable CompletableFuture<FlyingBlockMesh> mesh;

		Going(ClientLevel level, FlightPayload payload) {
			this.payload = payload;
			flight = new Flight(payload);
			light = new LightBefore(level, payload.box(), payload.box().moved(payload.offset()));
		}
	}

	private static @Nullable Going going;
	/** Read by the threads that make the terrain, so it is replaced and never changed. */
	private static volatile LongSet hidden = LongSets.emptySet();
	/** Likewise. */
	private static volatile @Nullable LightBefore lightBefore;
	private static int ticks;
	private static double now;

	private ClientFlight() {
	}

	/** Whether the first of it may be moving by now, for the eye. */
	public static boolean hasTakenOff() {
		return isActive() && (going.stage == Stage.FLYING || going.stage == Stage.LANDED);
	}

	/** Whether anything is somewhere else than it looks. */
	public static boolean isActive() {
		return going != null && going.stage != Stage.ANNOUNCED;
	}

	public static void announce(ClientLevel level, FlightPayload payload) {
		finish();
		TimeFreeze.boxes(level).putFlying(payload.from(), payload.maker(), payload.box());
		TimeFreeze.boxes(level).putFlying(payload.to(), payload.maker(), payload.box().moved(payload.offset()));
		going = new Going(level, payload);
		going.since = now;
		lightBefore = going.light;
	}

	/** Everything is in its new place now. */
	public static void depart(ClientLevel level, SwappedPayload news) {
		Going now = going;
		if (now == null || now.stage != Stage.ANNOUNCED) {
			return;
		}
		now.stage = Stage.MAKING;
		now.since = ClientFlight.now;
		now.added = new LongOpenHashSet(news.added());
		now.entities = new HashMap<>();
		news.moved().forEach(moved -> now.entities.put(moved.entity(), vector(moved.step())));
		now.structures = new HashMap<>();
		news.structures().forEach(structure -> now.structures.put(structure.id(), vector(structure.step())));
		if (Compat.CREATE) {
			now.blockEntities = handOver(level, now);
		}
		now.mesh = make(level, now);
	}

	private static List<BlockPos> handOver(ClientLevel level, Going now) {
		List<BlockEntity> blockEntities = new ArrayList<>();
		for (AABB area : new AABB[]{now.flight.box.bounds(), now.flight.box.moved(now.flight.offset).bounds()}) {
			ChunkPos.rangeClosed(ChunkPos.containing(BlockPos.containing(area.getMinPosition())), ChunkPos.containing(BlockPos.containing(area.getMaxPosition()))).forEach(chunk ->
					level.getChunk(chunk.x(), chunk.z()).getBlockEntities().forEach((pos, entity) -> {
						if (!now.flight.step(Vec3.atCenterOf(pos)).equals(Vec3.ZERO) && !blockEntities.contains(entity)) {
							blockEntities.add(entity);
						}
					}));
		}
		List<Entity> entities = new ArrayList<>();
		for (int id : now.entities.keySet()) {
			Entity entity = level.getEntity(id);
			if (entity != null) {
				entity.getSelfAndPassengers().forEach(entities::add);
			}
		}
		return FrozenFlywheel.handOver(level, blockEntities, entities).stream().map(BlockEntity::getBlockPos).toList();
	}

	private static void takeBack() {
		if (Compat.CREATE) {
			FrozenFlywheel.takeBack(Minecraft.getInstance().level);
		}
	}

	private static Vec3 vector(Vec3i step) {
		return new Vec3(step.getX(), step.getY(), step.getZ());
	}

	private static CompletableFuture<FlyingBlockMesh> make(ClientLevel level, Going now) {
		return CompletableFuture.supplyAsync(() -> {
			if (now.moves == null) {
				Long2LongMap moves = new Long2LongOpenHashMap();
				for (Long2LongMap.Entry move : BoxSwap.plan(now.flight.box, now.flight.offset, BitSet.valueOf(now.payload.movable())).long2LongEntrySet()) {
					moves.put(move.getLongValue(), move.getLongKey());
				}
				now.added.forEach(to -> {
					// They can end up a little outside when there is no room.
					Vec3 step = now.flight.step(Vec3.atCenterOf(BlockPos.of(to)));
					Vec3i way = step.equals(Vec3.ZERO) ? now.flight.offset : BlockPos.containing(step);
					moves.put(to, BlockPos.of(to).subtract(way).asLong());
				});
				now.moves = moves;
			}
			return FlyingBlockMesh.build(level, now.flight, now.moves, now.light);
		}, Util.backgroundExecutor());
	}

	/** Shows everything where it is, at once. */
	public static void finish() {
		Going old = going;
		going = null;
		if (old == null) {
			return;
		}
		if (old.mesh != null) {
			old.mesh.thenAcceptAsync(FlyingBlockMesh::close, Minecraft.getInstance());
		}
		show(old);
		takeBack();
		FlyingBlocks.clear();
		FlyingBlocks.place(null);
	}

	private static void show(Going old) {
		hidden = LongSets.emptySet();
		lightBefore = null;
		makeTerrainAgain(old);
	}

	/** On leaving the level. */
	public static void clear() {
		if (going != null) {
			going = null;
			hidden = LongSets.emptySet();
			lightBefore = null;
			takeBack();
			FlyingBlocks.clear();
			FlyingBlocks.place(null);
		}
	}

	public static void tick() {
		ticks++;
	}

	// --- each frame -------------------------------------------------------------------------------

	public static void beforeFrame(ClientLevel level, float partialTick) {
		now = ticks + partialTick;
		Going current = going;
		if (current == null) {
			return;
		}
		if (current.mesh != null && current.mesh.isDone()) {
			CompletableFuture<FlyingBlockMesh> mesh = current.mesh;
			current.mesh = null;
			if (mesh.isCompletedExceptionally()) {
				LOGGER.error("Could not show blocks flying", mesh.exceptionNow());
				finish();
				return;
			}
			FlyingBlocks.upload(mesh.join());
			if (current.stage == Stage.MAKING) {
				LongSet places = new LongOpenHashSet(current.moves.keySet());
				List<BlockPos> blockEntities = new ArrayList<>();
				places.forEach(place -> {
					if (level.getBlockState(BlockPos.of(place)).hasBlockEntity()) {
						blockEntities.add(BlockPos.of(place));
					}
				});
				current.blockEntities = blockEntities;
				hidden = places;
				if (Compat.CREATE) {
					// Those that lost blocks to the swap show that from now on.
					FrozenVisuals.changed(FrozenFlywheel::isContraption);
				}
				next(current, Stage.CLEARING);
				makeTerrainAgain(current);
			}
		}
		double passed = now - current.since;
		switch (current.stage) {
			case ANNOUNCED, MAKING -> {
				if (passed > PATIENCE) {
					finish();
					return;
				}
			}
			case CLEARING -> {
				if (isTerrainDone(current, passed)) {
					next(current, Stage.FLYING);
				}
			}
			case FLYING -> {
				current.flight.time = Math.min(1.0, passed / current.payload.ticks());
				if (!current.refreshed && current.flight.time > 0.3) {
					// By now the light in the new places is known.
					current.refreshed = true;
					current.mesh = make(level, current);
				}
				if (current.flight.time >= 1.0 && current.mesh == null) {
					next(current, Stage.LANDED);
					show(current);
				}
			}
			case LANDED -> {
				if (isTerrainDone(current, passed)) {
					going = null;
					takeBack();
					FlyingBlocks.clear();
					FlyingBlocks.place(null);
					return;
				}
			}
		}
		FlyingBlocks.place(isActive() ? current.flight : null);
	}

	private static void next(Going current, Stage stage) {
		current.stage = stage;
		current.since = now;
		current.quietFrames = 0;
	}

	private static boolean isTerrainDone(Going current, double passed) {
		// Some frames must have gone by for the game to notice what has to be made.
		current.quietFrames = isTerrainMade(current) ? current.quietFrames + 1 : 0;
		return current.quietFrames >= 3 || passed > TERRAIN_PATIENCE;
	}

	private static boolean isTerrainMade(Going current) {
		if (Compat.SODIUM) {
			return SodiumTerrain.isDone();
		}
		return current.terrain.longStream().allMatch(ClientFlight::isTerrainMade);
	}

	private static @Nullable TerrainPart terrain(long section) {
		ViewArea area = ((LevelRendererAccessor) Minecraft.getInstance().levelRenderer).getViewArea();
		return area != null && ((ViewAreaAccessor) area).findRenderSection(section) instanceof TerrainPart part ? part : null;
	}

	private static boolean isTerrainMade(long section) {
		TerrainPart part = terrain(section);
		return part == null || part.hearthAndHeritage$isDone();
	}

	private static boolean looksLikeNow(long section) {
		if (Compat.SODIUM) {
			return SodiumTerrain.looksLikeNow(section);
		}
		TerrainPart part = terrain(section);
		return part == null || part.hearthAndHeritage$looksLikeNow();
	}

	/** Whether blocks that go from one section to another are seen as part of the terrain right now, before or after their flight. */
	static boolean isStillInTerrain(long from, long to) {
		Going current = going;
		if (current == null) {
			return true;
		}
		return switch (current.stage) {
			case ANNOUNCED, MAKING -> true;
			case CLEARING -> !looksLikeNow(from);
			case FLYING -> false;
			case LANDED -> looksLikeNow(to);
		};
	}

	/** A section of the game's own terrain. */
	public interface TerrainPart {
		/** Whether there is nothing to wait for. */
		boolean hearthAndHeritage$isDone();

		/** Whether it looks like the blocks in it do now. */
		boolean hearthAndHeritage$looksLikeNow();
	}

	private static void makeTerrainAgain(Going current) {
		if (Minecraft.getInstance().level == null) {
			return;
		}
		LongSet sections = new LongOpenHashSet();
		for (AABB area : new AABB[]{current.flight.box.bounds(), current.flight.box.moved(current.flight.offset).bounds()}) {
			SectionPos.betweenClosedStream(SectionPos.blockToSectionCoord(Mth.floor(area.minX) - 1), SectionPos.blockToSectionCoord(Mth.floor(area.minY) - 1),
					SectionPos.blockToSectionCoord(Mth.floor(area.minZ) - 1), SectionPos.blockToSectionCoord(Mth.floor(area.maxX) + 1),
					SectionPos.blockToSectionCoord(Mth.floor(area.maxY) + 1), SectionPos.blockToSectionCoord(Mth.floor(area.maxZ) + 1))
					.forEach(section -> sections.add(section.asLong()));
		}
		current.added.forEach(pos -> sections.add(SectionPos.blockToSection(pos)));
		if (lightBefore == null) {
			sections.addAll(current.lightLater);
			current.lightLater.clear();
		}
		current.terrain = sections;
		sections.forEach(section -> Minecraft.getInstance().levelRenderer.setSectionDirty(SectionPos.x(section), SectionPos.y(section), SectionPos.z(section)));
	}

	// --- what the rest of the game asks -----------------------------------------------------------

	/** Whether a part of the terrain stays the way it is for now, although blocks in it have changed. */
	public static boolean holds(int sectionX, int sectionY, int sectionZ) {
		Going current = going;
		if (current == null || current.stage != Stage.ANNOUNCED && current.stage != Stage.MAKING) {
			return false;
		}
		AABB section = AABB.encapsulatingFullBlocks(new BlockPos(sectionX << 4, sectionY << 4, sectionZ << 4), new BlockPos((sectionX << 4) + 15, (sectionY << 4) + 15, (sectionZ << 4) + 15));
		return section.intersects(current.flight.box.bounds().inflate(1)) || section.intersects(current.flight.box.moved(current.flight.offset).bounds().inflate(1));
	}

	/** Whether to leave a part of the terrain as it is until everything has landed, although it has become lighter or darker. */
	public static boolean lightLater(SectionPos section) {
		Going current = going;
		if (current == null || lightBefore == null) {
			return false;
		}
		for (FreezeBox box : new FreezeBox[]{current.flight.box, current.flight.box.moved(current.flight.offset)}) {
			AABB area = box.bounds().inflate(16);
			if (section.maxBlockX() >= area.minX && section.minBlockX() <= area.maxX && section.maxBlockZ() >= area.minZ && section.minBlockZ() <= area.maxZ) {
				current.lightLater.add(section.asLong());
				return true;
			}
		}
		return false;
	}

	/** What the terrain is lit with. Until everything has landed, it stays at least as light as it was. Called by other threads, too. */
	public static int brightness(LightLayer layer, BlockPos pos, int light) {
		LightBefore before = lightBefore;
		return before == null ? light : Math.max(light, before.at(layer, pos));
	}

	/** Whether a block is on its way and must not be seen in its place. Called by other threads, too. */
	public static boolean isHidden(BlockPos pos) {
		LongSet now = hidden;
		return !now.isEmpty() && now.contains(pos.asLong());
	}

	/** Takes the blocks that are on their way out of the copy of a section from which its terrain is made. */
	public static void hide(BlockState[] blocks, SectionPos section, SlotOf slot) {
		LongSet now = hidden;
		if (now.isEmpty()) {
			return;
		}
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					if (now.contains(BlockPos.asLong(section.minBlockX() + x, section.minBlockY() + y, section.minBlockZ() + z))) {
						blocks[slot.of(x, y, z)] = Blocks.AIR.defaultBlockState();
					}
				}
			}
		}
	}

	@FunctionalInterface
	public interface SlotOf {
		int of(int x, int y, int z);
	}

	/** The chests, signs and the like among the flying blocks. */
	public static List<BlockEntity> blockEntities(ClientLevel level) {
		if (going == null || going.blockEntities.isEmpty()) {
			return List.of();
		}
		List<BlockEntity> found = new ArrayList<>();
		for (BlockPos pos : going.blockEntities) {
			BlockEntity entity = level.getBlockEntity(pos);
			if (entity != null && !(Compat.CREATE && FrozenFlywheel.draws(entity))) {
				found.add(entity);
			}
		}
		return found;
	}

	/** Whether the terrain only still knows about a chest or the like that is gone, because it has already taken off. */
	public static boolean hasLeft(BlockEntity entity) {
		return entity.isRemoved() && isActive() && going.stage != Stage.MAKING;
	}

	/** How far from its place a chest or the like is seen right now. */
	public static Vec3 displacement(BlockEntity entity) {
		return entity.isRemoved() ? Vec3.ZERO : displacement(Vec3.atCenterOf(entity.getBlockPos()));
	}

	/** The same for something in the air that belongs to neither. */
	public static Vec3 displacement(Vec3 at) {
		return isActive() ? going.flight.displacement(at, going.flight.step(at)) : Vec3.ZERO;
	}

	/** Whether the blocks that were taken out of contraptions have left them, for the eye. */
	public static boolean isUnderWay() {
		return isActive() && going.stage != Stage.MAKING;
	}

	public static boolean isFlying(Entity entity) {
		return isActive() && going.entities.containsKey(entity.getRootVehicle().getId());
	}

	public static Vec3 displacement(Entity entity) {
		if (!isActive() || going.entities.isEmpty()) {
			return Vec3.ZERO;
		}
		Entity root = entity.getRootVehicle();
		Vec3 way = going.entities.get(root.getId());
		return way == null ? Vec3.ZERO : going.flight.displacement(root.getBoundingBox().getCenter(), way);
	}

	/** For a structure of another mod, see {@link SwappedPayload.Structure}. */
	public static Vec3 displacement(UUID structure, Vec3 center) {
		Vec3 way = isActive() ? going.structures.get(structure) : null;
		return way == null ? Vec3.ZERO : going.flight.displacement(center, way);
	}
}

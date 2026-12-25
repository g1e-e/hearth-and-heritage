package dev.g1ee.hearthandheritage.worldheart;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HugeMushroomBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * The ground around the spot a grab took hold of, as a pattern that can be stretched.
 *
 * <p>The ground is remembered as it was. For each shape it is pulled into, every place in that shape shows the block
 * that this spot of the ground had before: the same column, and as far down as it is in proportion. So whatever the
 * ground is made of, by nature, by a mod or by hand, its layers and patterns get longer but stay in order. About as
 * much ground sinks around it as comes up. Pulled back, everything is as it was.
 *
 * <p>Blocks that keep something, like furnaces, are never doubled or lost: each is shown once. What stands on the
 * ground, like trees, rides along on it.
 */
final class Clay {
	/** How many blocks deep the ground is stretched. */
	private static final int SHALLOWEST = 6;
	private static final int DEEPEST = 12;
	private static final double DEPTH_PER_RADIUS = 1.25;
	/** How high above the old surface the foot of the stretch can rise. */
	private static final int MAX_RISE = 15;
	/** How far the sheet is drawn in from: for each block of radius, and for each block it is stretched. */
	private static final double WIDTH_PER_RADIUS = 1.2;
	private static final double WIDTH_PER_LENGTH = 0.25;
	private static final int MAX_WIDTH = 64;
	/** The part of a cylinder that a bell of the same width and height fills. */
	private static final double BELL = 0.2974;
	/** Even the tip is this thick, to stay in one piece. */
	private static final double THINNEST = 0.8;
	/** However long it gets, it stays this thick. */
	static final double ROPE_PER_RADIUS = 0.22;
	private static final int DAYLIGHT = 8;
	private static final int MAX_RIDERS = 40000;
	private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS | Block.UPDATE_SKIP_ON_PLACE;
	private static final SimplexNoise NOISE = new SimplexNoise(RandomSource.create(5L));
	private static final List<TagKey<Block>> TERRAIN = List.of(BlockTags.OVERWORLD_CARVER_REPLACEABLES, BlockTags.NETHER_CARVER_REPLACEABLES,
			BlockTags.COAL_ORES, BlockTags.IRON_ORES, BlockTags.COPPER_ORES, BlockTags.GOLD_ORES, BlockTags.REDSTONE_ORES, BlockTags.LAPIS_ORES,
			BlockTags.DIAMOND_ORES, BlockTags.EMERALD_ORES, BlockTags.ICE);

	/** One block of the ground as it was. */
	private static final class Piece {
		final long home;
		final double across;
		final int depth;
		final double noise;
		/** Whether water was over it. */
		final boolean flooded;
		/** Whether it keeps something, so that there must always be exactly one. */
		final boolean single;
		BlockState state;
		@Nullable CompoundTag data;
		/** Where it is now, if there is only one. */
		long at;

		Piece(long home, double across, int depth, boolean flooded, BlockState state) {
			this.home = home;
			this.at = home;
			this.across = across;
			this.depth = depth;
			this.flooded = flooded;
			this.state = state;
			this.single = state.hasBlockEntity();
			this.noise = noise(BlockPos.of(home), 7.0);
		}

		BlockState stateAt(long place) {
			return place == home ? state : Ground.moved(state);
		}
	}

	/** Where ground has sunk away. */
	private static final Piece NOTHING = new Piece(Long.MIN_VALUE, 0.0, 0, false, Blocks.AIR.defaultBlockState());

	/** Something standing on the sheet, block by block. */
	private static final class Rider {
		final int id;
		final BlockPos offset;
		BlockState state;
		@Nullable CompoundTag data;
		BlockPos at;
		boolean inWorld = true;

		Rider(int id, BlockPos offset, BlockPos at, BlockState state) {
			this.id = id;
			this.offset = offset;
			this.at = at;
			this.state = state;
		}
	}

	/** Riders that stay together. */
	private static final class Load {
		final Piece on;
		final List<Rider> riders = new ArrayList<>();
		/** The block it stands on now. */
		long at;

		Load(Piece on) {
			this.on = on;
			this.at = on.home;
		}
	}

	/** An open place over the old surface. */
	private record Gap(long at, double across, int height, double noise) {
	}

	private final ServerLevel level;
	private final Ground ground;
	private final Vec3 anchor;
	/** The way the surface faces, and the way its layers are stacked. */
	private final Direction up;
	private final Vec3 outward;
	private final Vec3 east;
	private final Vec3 south;
	private final double widest;
	private final int deep;
	/** From the middle outward. */
	private final List<Piece> pieces = new ArrayList<>();
	/** The same for each of them, close together because every change goes through all: how far out, and how deep about. */
	private final double[] acrosses;
	private final double[] depths;
	private final int[] layers;
	private final long[] columns;
	private final List<Gap> gaps = new ArrayList<>();
	private final Long2ObjectOpenHashMap<Piece> homes = new Long2ObjectOpenHashMap<>();
	/** The blocks that there is only one of. */
	private final List<Piece> singles = new ArrayList<>();
	/** Told in which order changes should be seen, from 0 to 1. */
	interface Steps {
		void add(long place, double when);
	}

	/** How far out the surface is in every column. */
	private final Long2IntOpenHashMap tops = new Long2IntOpenHashMap();
	/** What is shown where. Places of the old ground that are not in here are as they were. */
	private Long2ObjectOpenHashMap<Piece> shape = new Long2ObjectOpenHashMap<>();
	/** How far along the slender part its blocks are, and how long it is. */
	private Long2DoubleOpenHashMap along = new Long2DoubleOpenHashMap();
	private double whole;
	private final List<Load> loads = new ArrayList<>();
	private final Long2ObjectOpenHashMap<Rider> riderAt = new Long2ObjectOpenHashMap<>();
	/** What was in open places before the sheet went there. */
	private final Long2ObjectOpenHashMap<BlockState> background = new Long2ObjectOpenHashMap<>();
	private int lastId;
	private int raised;

	Clay(ServerLevel level, Ground ground, Vec3 anchor, BlockPos hit, Vec3 face, double radius, double reach) {
		this.level = level;
		this.ground = ground;
		this.anchor = anchor;
		this.widest = Math.min(MAX_WIDTH, Math.max(2.0 * radius, radius * WIDTH_PER_RADIUS + reach * WIDTH_PER_LENGTH));
		this.deep = (int) Mth.clamp(Math.round(radius * DEPTH_PER_RADIUS), SHALLOWEST, DEEPEST);
		LongArrayList surface = crawl(hit);
		Vec3 facing = facing(surface, face);
		this.up = facing.y > 0.35 ? Direction.UP : Direction.getApproximateNearest(facing);
		this.outward = up.getUnitVec3();
		tops.defaultReturnValue(Integer.MIN_VALUE);
		this.east = outward.cross(Math.abs(outward.x) < 0.7 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 0.0, 1.0)).normalize();
		this.south = outward.cross(east);
		dig(surface);
		rise(surface);
		pieces.sort(Comparator.comparingDouble(piece -> piece.across));
		int count = pieces.size();
		acrosses = new double[count];
		depths = new double[count];
		layers = new int[count];
		columns = new long[count];
		for (int i = 0; i < count; i++) {
			acrosses[i] = pieces.get(i).across;
			layers[i] = pieces.get(i).depth;
			columns[i] = column(BlockPos.of(pieces.get(i).home));
			depths[i] = pieces.get(i).depth - 0.5 + 0.35 * pieces.get(i).noise;
		}
		findRiders(surface);
	}

	// --- taking hold ------------------------------------------------------------------------------

	/** Any full block is ground, whoever made it. Trees are not, they stand on it. */
	private static boolean isTerrain(BlockState state) {
		if (!state.getFluidState().isEmpty() || Ground.isOpen(state) || state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES) || state.getBlock() instanceof HugeMushroomBlock) {
			return false;
		}
		return state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) || TERRAIN.stream().anyMatch(state::is)
				|| state.is(Blocks.DIRT_PATH) || state.is(Blocks.FARMLAND) || state.is(Blocks.SOUL_SAND) || state.is(Blocks.MUD);
	}

	private boolean isSheet(BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		// A chest counts too if it is buried.
		return (isTerrain(state) || state.hasBlockEntity() && isTerrain(level.getBlockState(pos.above()))) && ground.mayDig(pos, state);
	}

	/** Whether the sheet can be seen from here: air, but also what stands on the ground. */
	private boolean isAbove(BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return !isTerrain(state) && !Ground.isImmovable(state);
	}

	private boolean inReach(BlockPos pos) {
		return pos.distToCenterSqr(anchor) < Mth.square(widest * 1.3) && ground.isLoaded(pos.getX(), pos.getZ());
	}

	/** All of the surface that is connected to where it was hit. */
	private LongArrayList crawl(BlockPos hit) {
		LongArrayList surface = new LongArrayList();
		LongOpenHashSet seen = new LongOpenHashSet();
		// What stands on the ground was hit: go down to the ground.
		BlockPos start = hit;
		for (int i = 0; i < 48 && !isTerrain(level.getBlockState(start)); i++) {
			start = start.below();
		}
		LongArrayList queue = new LongArrayList(new long[]{start.asLong()});
		seen.add(start.asLong());
		BlockPos.MutableBlockPos side = new BlockPos.MutableBlockPos();
		boolean outside = false;
		for (int i = 0; i < queue.size(); i++) {
			BlockPos pos = BlockPos.of(queue.getLong(i));
			boolean open = false;
			for (Direction direction : Direction.values()) {
				// Out in the open it stays there instead of crawling into caves.
				if (isAbove(side.setWithOffset(pos, direction))) {
					int light = level.getBrightness(LightLayer.SKY, side);
					outside |= i == 0 && light >= DAYLIGHT;
					open |= !outside || light >= DAYLIGHT;
				}
			}
			if (!open && i > 0) {
				continue;
			}
			if (isSheet(pos)) {
				surface.add(pos.asLong());
			}
			for (int x = -1; x <= 1; x++) {
				for (int y = -1; y <= 1; y++) {
					for (int z = -1; z <= 1; z++) {
						side.setWithOffset(pos, x, y, z);
						if (seen.add(side.asLong()) && inReach(side) && isTerrain(level.getBlockState(side))) {
							queue.add(side.asLong());
						}
					}
				}
			}
		}
		return surface;
	}

	private Vec3 facing(LongArrayList surface, Vec3 face) {
		Vec3 sum = face.scale(4.0);
		for (long packed : surface) {
			BlockPos pos = BlockPos.of(packed);
			if (pos.distToCenterSqr(anchor) < 64.0) {
				for (Direction direction : Direction.values()) {
					if (isAbove(pos.relative(direction))) {
						sum = sum.add(direction.getUnitVec3());
					}
				}
			}
		}
		return sum.lengthSqr() < 1.0 ? face : sum.normalize();
	}

	/** How far out this is. */
	private int out(BlockPos pos) {
		return pos.get(up.getAxis()) * up.getAxisDirection().getStep();
	}

	/** The same for every block over or under this one. */
	private long column(BlockPos pos) {
		return pos.relative(up.getAxis(), -pos.get(up.getAxis())).asLong();
	}

	private double across(BlockPos pos) {
		Vec3 from = Vec3.atCenterOf(pos).subtract(anchor);
		return from.subtract(outward.scale(from.dot(outward))).length();
	}

	private void dig(LongArrayList surface) {
		LongOpenHashSet seen = new LongOpenHashSet(surface);
		LongArrayList edge = surface;
		LongOpenHashSet flooded = new LongOpenHashSet();
		for (long packed : surface) {
			if (level.getFluidState(BlockPos.of(packed).above()).is(FluidTags.WATER)) {
				flooded.add(packed);
			}
		}
		for (int depth = 1; depth <= deep; depth++) {
			LongArrayList next = new LongArrayList();
			for (long packed : edge) {
				BlockPos pos = BlockPos.of(packed);
				double across = across(pos);
				if (across >= widest) {
					continue;
				}
				Piece piece = new Piece(packed, across, depth, flooded.contains(packed), level.getBlockState(pos));
				pieces.add(piece);
				homes.put(packed, piece);
				if (piece.single) {
					singles.add(piece);
				}
				if (depth == 1) {
					long column = column(pos);
					tops.put(column, Math.max(tops.get(column), out(pos)));
				}
				for (Direction direction : Direction.values()) {
					BlockPos side = pos.relative(direction);
					if (!seen.contains(side.asLong()) && ground.isLoaded(side.getX(), side.getZ()) && isSheet(side)) {
						seen.add(side.asLong());
						next.add(side.asLong());
						if (piece.flooded) {
							flooded.add(side.asLong());
						}
					}
				}
			}
			edge = next;
		}
	}

	private void rise(LongArrayList surface) {
		LongOpenHashSet seen = new LongOpenHashSet();
		LongArrayList edge = surface;
		for (int height = 0; height <= MAX_RISE; height++) {
			LongArrayList next = new LongArrayList();
			for (long packed : edge) {
				BlockPos pos = BlockPos.of(packed);
				double across = across(pos);
				// Only the inner half ever rises.
				if (across >= widest * 0.55) {
					continue;
				}
				if (height > 0) {
					gaps.add(new Gap(packed, across, height, noise(pos, 6.0)));
				}
				for (Direction direction : Direction.values()) {
					BlockPos side = pos.relative(direction);
					if (seen.add(side.asLong()) && isAbove(side)) {
						next.add(side.asLong());
					}
				}
			}
			edge = next;
		}
	}

	private static boolean isFragile(ServerLevel level, BlockState state) {
		return Ground.isOpen(state) || Ground.isLoose(level, state);
	}

	private boolean isRider(BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return !state.isAir() && !(state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) && isAbove(pos)
				&& state.getFluidState().isEmpty() && ground.mayDig(pos, state);
	}

	/** Finds what stands on the surface. Each tree or house is one load, and so is each flower. */
	private void findRiders(LongArrayList surface) {
		record Step(BlockPos at, Load load) {
		}
		LongOpenHashSet seen = new LongOpenHashSet();
		List<Step> queue = new ArrayList<>();
		for (Direction direction : new Direction[]{Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.DOWN}) {
			for (long packed : surface) {
				Piece piece = homes.get(packed);
				BlockPos base = BlockPos.of(packed).relative(direction);
				if (piece == null || seen.contains(base.asLong()) || !isRider(base)) {
					continue;
				}
				boolean fragile = isFragile(level, level.getBlockState(base));
				if (!fragile && direction != Direction.UP) {
					continue; // trees reach the ground somewhere, and hills touch their leaves
				}
				Load load = new Load(piece);
				loads.add(load);
				LongArrayList bases = new LongArrayList(new long[]{base.asLong()});
				seen.add(base.asLong());
				for (int i = 0; i < bases.size(); i++) {
					BlockPos pos = BlockPos.of(bases.getLong(i));
					queue.add(new Step(pos, load));
					for (int x = -1; !fragile && x <= 1; x++) {
						for (int z = -1; z <= 1; z++) {
							BlockPos side = pos.offset(x, 0, z);
							if (!seen.contains(side.asLong()) && homes.containsKey(side.below().asLong()) && isRider(side) && !isFragile(level, level.getBlockState(side))) {
								seen.add(side.asLong());
								bases.add(side.asLong());
							}
						}
					}
				}
			}
		}
		for (int i = 0; i < queue.size() && i < MAX_RIDERS; i++) {
			Step step = queue.get(i);
			BlockState state = level.getBlockState(step.at());
			Rider rider = new Rider(++lastId, step.at().subtract(BlockPos.of(step.load().on.home)), step.at(), state);
			step.load().riders.add(rider);
			riderAt.put(step.at().asLong(), rider);
			boolean fragile = isFragile(level, state);
			for (Direction direction : Direction.values()) {
				BlockPos side = step.at().relative(direction);
				if ((!fragile || direction == Direction.UP) && !seen.contains(side.asLong()) && inReach(side) && isRider(side)) {
					seen.add(side.asLong());
					queue.add(new Step(side, step.load()));
				}
			}
		}
	}

	// --- the shape --------------------------------------------------------------------------------

	/** Blocks above the old surface. */
	int raised() {
		return raised;
	}

	/** Whether there was solid ground here before the grab. */
	boolean wasGround(BlockPos pos) {
		long packed = pos.asLong();
		if (homes.containsKey(packed)) {
			return true;
		}
		return at(packed) == null && !riderAt.containsKey(packed) && !Ground.isOpen(level.getBlockState(pos)) && !Ground.isLoose(level, level.getBlockState(pos));
	}

	/** The block of the old ground that is shown here now. */
	private @Nullable Piece at(long packed) {
		Piece piece = shape.get(packed);
		return piece == NOTHING ? null : piece != null ? piece : homes.get(packed);
	}

	private static double noise(BlockPos pos, double scale) {
		return NOISE.getValue(pos.getX() / scale, pos.getY() / scale, pos.getZ() / scale);
	}

	/** The line the slender part follows, and how it is turned around it. */
	private static final class Spine {
		final Vec3[] points;
		final Vec3[] ways;
		final Vec3[] rights;
		final double[] along;

		Spine(List<Vec3> way, Vec3 right) {
			int steps = way.size() - 1;
			points = way.toArray(Vec3[]::new);
			ways = new Vec3[steps + 1];
			rights = new Vec3[steps + 1];
			along = new double[steps + 1];
			for (int i = 1; i <= steps; i++) {
				along[i] = along[i - 1] + points[i].distanceTo(points[i - 1]);
			}
			Vec3 last = null;
			for (int i = 0; i <= steps; i++) {
				Vec3 ahead = points[Math.min(steps, i + 2)].subtract(points[Math.max(0, i - 2)]);
				ways[i] = ahead.lengthSqr() < 0.01 && last != null ? last : ahead.normalize();
				last = ways[i];
				Vec3 turned = right.subtract(ways[i].scale(right.dot(ways[i])));
				right = turned.lengthSqr() < 1.0E-4 ? ways[i].cross(Math.abs(ways[i].y) < 0.7 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0)).normalize() : turned.normalize();
				rights[i] = right;
			}
		}

		/** Whether it turns so much here that slices across it leave gaps on the outside. */
		boolean turns(int i) {
			return ways[Math.max(0, i - 2)].dot(ways[Math.min(ways.length - 1, i + 2)]) < 0.96;
		}

		double whole() {
			return along[along.length - 1];
		}
	}

	/** A place in the new shape, and the block that belongs there. */
	private record Place(long at, Piece piece, double height, double depth) {
	}

	/**
	 * Stretches the ground along this line.
	 *
	 * @param volume how many blocks the slender part gets
	 */
	void stretch(Stroke stroke, double radius, double volume, LongSet occupied, Steps steps) {
		if (stroke.length() < 0.7) {
			if (!shape.isEmpty()) {
				apply(new Long2ObjectOpenHashMap<>(), List.of(), new Long2DoubleOpenHashMap(), 0.0, steps);
				raised = 0;
			}
			return;
		}

		Spine line = new Spine(stroke.points(), east);
		double whole = line.whole();
		double neck = Math.min(radius * 0.9, Math.sqrt(volume / (Math.PI * BELL * whole)));
		// The further it is pulled, the more ground around is drawn in.
		double width = Math.min(widest, Math.max(radius * WIDTH_PER_RADIUS + whole * WIDTH_PER_LENGTH, neck * 1.9));
		double skirt = Math.max(width * 0.5, Math.min(neck * 1.15, width * 0.55));

		// Where it rises over the old surface. The foot leans the way it goes, and is only as high as that rises.
		Vec3[] leans = new Vec3[MAX_RISE + 1];
		double rise = 0.0;
		for (int height = 0, i = 0; height <= MAX_RISE; height++) {
			while (i < line.points.length - 1) {
				Vec3 from = line.points[i + 1].subtract(anchor);
				double out = from.dot(outward);
				if (rise >= height || out < rise - 1.0 || Math.hypot(from.dot(east), from.dot(south)) > 2.0 + 1.5 * Math.max(0.0, out)) {
					break;
				}
				rise = Math.max(rise, out);
				i++;
			}
			leans[height] = line.points[i];
		}
		Outline outline = new Outline(whole, neck, Math.max(THINNEST, radius * ROPE_PER_RADIUS), skirt, Math.min(whole, rise + neck), leans);
		Long2DoubleOpenHashMap mounds = new Long2DoubleOpenHashMap();
		List<Place> raisedPlaces = new ArrayList<>();
		LongOpenHashSet rising = new LongOpenHashSet();
		for (Gap gap : gaps) {
			BlockPos pos = BlockPos.of(gap.at());
			double height = gap.height() - 0.5;
			double at = fromMiddle(pos, leans[gap.height()]) / (1.0 + 0.1 * gap.noise());
			if (at <= outline.foot(height) && canFill(pos, occupied) && rising.add(gap.at())) {
				double mound = mounds.computeIfAbsent(column(pos), column -> mound(pos, outline));
				double depth = drawnOut(Math.max(0.0, mound - height), mound);
				Piece piece = under(pos, depth);
				if (piece != null) {
					raisedPlaces.add(new Place(gap.at(), piece, height, depth));
				}
			}
		}
		Long2DoubleOpenHashMap along = new Long2DoubleOpenHashMap();
		for (int i = 0; i < line.points.length; i++) {
			Vec3 middle = line.points[i];
			Vec3 way = line.ways[i];
			Vec3 right = line.rights[i];
			Vec3 other = way.cross(right);
			double wide = outline.slender(line.along[i]);
			double reach = wide * 1.12 + 0.6;
			boolean turns = line.turns(i);
			for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(middle.subtract(reach, reach, reach)), BlockPos.containing(middle.add(reach, reach, reach)))) {
				double fromX = pos.getX() + 0.5 - middle.x;
				double fromY = pos.getY() + 0.5 - middle.y;
				double fromZ = pos.getZ() + 0.5 - middle.z;
				double forward = fromX * way.x + fromY * way.y + fromZ * way.z;
				boolean fills = turns && fromX * fromX + fromY * fromY + fromZ * fromZ <= wide * wide;
				if (Math.abs(forward) > 0.7 && !fills) {
					continue;
				}
				double x = fromX * right.x + fromY * right.y + fromZ * right.z;
				double y = fromX * other.x + fromY * other.y + fromZ * other.z;
				double away = Math.sqrt(x * x + y * y);
				if (away > reach || rising.contains(pos.asLong())) {
					continue;
				}
				double at = away / (1.0 + 0.1 * noise(pos, 6.0));
				if (at <= wide && canFill(pos, occupied)) {
					double height = Math.max(0.0, line.along[i] + forward);
					// Its layers go by how far along it is, so they show in its sides like in a cliff.
					double depth = drawnOut(whole - height, whole);
					Piece piece = under(BlockPos.containing(anchor.add(east.scale(x)).add(south.scale(y))), depth);
					rising.add(pos.asLong());
					if (piece != null) {
						raisedPlaces.add(new Place(pos.asLong(), piece, height, depth));
						along.put(pos.asLong(), height);
					}
				}
			}
		}

		// The ground further out sinks by as much.
		int count = countWithin(width);
		double inner = skirt * 0.8;
		double[] sinks = new double[count];
		int low = 0;
		for (int i = 0; i < count; i++) {
			double dip = dip(acrosses[i], inner, width);
			sinks[i] = dip < 0.02 ? Double.MAX_VALUE : depths[i] / dip;
			low += dip < 0.02 ? 0 : 1;
		}
		if (raisedPlaces.size() > low) {
			// Not enough ground around to feed it: the tip stays shorter.
			raisedPlaces.sort(Comparator.comparingDouble(Place::height));
			raisedPlaces.subList(low, raisedPlaces.size()).clear();
		}
		int sunk = raisedPlaces.size();
		double level = sunk == 0 ? 0.0 : smallest(sinks, sunk);
		Long2ObjectOpenHashMap<Piece> next = new Long2ObjectOpenHashMap<>(count + sunk);
		List<Place> places = new ArrayList<>(raisedPlaces);
		int down = 0;
		for (int i = 0; i < count; i++) {
			if (down < sunk && sinks[i] <= level) {
				down++;
				next.put(pieces.get(i).home, NOTHING);
				continue;
			}
			double under = layers[i] - 0.5;
			double depth;
			if (acrosses[i] <= inner) {
				double mound = mounds.computeIfAbsent(columns[i], column -> mound(BlockPos.of(column), outline));
				depth = drawnOut(mound + under, mound);
			} else {
				// What is left of it is drawn thinner.
				double gone = Math.min(deep - 1.0, level * dip(acrosses[i], inner, width));
				depth = Math.max(0.0, deep * (under - gone) / (deep - gone));
			}
			boolean same = Mth.floor(depth) == layers[i] - 1;
			if (same && layers[i] > 1 && !pieces.get(i).single) {
				continue; // as it was
			}
			Piece piece = pieces.get(i);
			if (same) {
				places.add(new Place(piece.home, piece, 0.5 - piece.depth, depth));
				continue;
			}
			BlockPos home = BlockPos.of(piece.home);
			Piece shown = find(home, out(home) + piece.depth - 1 - Mth.floor(depth));
			places.add(new Place(piece.home, shown == null ? piece : shown, 0.5 - piece.depth, depth));
		}
		for (Place place : places) {
			next.put(place.at(), place.piece());
		}
		keepSingles(places, next);
		apply(next, places, along, whole, steps);
		raised = sunk;
	}

	/** The value that this many are not above. */
	private static double smallest(double[] values, int wanted) {
		int[] buckets = new int[1024];
		for (double value : values) {
			buckets[bucket(value)]++;
		}
		int bucket = 0;
		int before = 0;
		while (before + buckets[bucket] < wanted) {
			before += buckets[bucket++];
		}
		double[] close = new double[buckets[bucket]];
		int count = 0;
		for (double value : values) {
			if (bucket(value) == bucket) {
				close[count++] = value;
			}
		}
		Arrays.sort(close);
		return close[wanted - before - 1];
	}

	private static int bucket(double value) {
		return (int) Mth.clamp(value * 32.0, 0.0, 1023.0);
	}

	private static double dip(double across, double inner, double width) {
		double x = (across - inner) / (width - inner);
		return x <= 0.0 ? 0.0 : Mth.square(Math.sin(Math.PI * x));
	}

	/** The old block this far under the surface, in the column this is in. */
	private @Nullable Piece under(BlockPos pos, double depth) {
		for (int i = 0; i < 8; i++) {
			int top = tops.get(column(pos));
			if (top != Integer.MIN_VALUE) {
				return find(pos, top - Mth.floor(depth));
			}
			// No ground there, so a bit closer to the middle.
			pos = BlockPos.containing(anchor.lerp(Vec3.atCenterOf(pos), 0.7));
		}
		return null;
	}

	/** The old block at this height of a column, or the closest one over it. Caves are closed that way. */
	private @Nullable Piece find(BlockPos pos, int out) {
		BlockPos.MutableBlockPos place = pos.mutable().move(up, out - out(pos));
		for (int i = 0; i <= deep; i++) {
			Piece piece = homes.get(place.asLong());
			if (piece != null) {
				return piece;
			}
			place.move(up);
		}
		place.move(up, -deep - 1);
		for (int i = 0; i <= deep; i++) {
			Piece piece = homes.get(place.asLong());
			if (piece != null) {
				return piece;
			}
			place.move(up.getOpposite());
		}
		return null;
	}

	/** Every block that keeps something gets one place, and the block next to it fills in for it in the others. */
	private void keepSingles(List<Place> places, Long2ObjectOpenHashMap<Piece> next) {
		if (singles.isEmpty()) {
			return;
		}
		Long2ObjectOpenHashMap<Place> best = new Long2ObjectOpenHashMap<>();
		for (Place place : places) {
			if (place.piece().single) {
				Place other = best.get(place.piece().home);
				if (other == null || distance(place.at(), place.piece().at) < distance(other.at(), place.piece().at)) {
					best.put(place.piece().home, place);
				}
				next.put(place.at(), plainNear(place.piece()));
			}
		}
		LongOpenHashSet taken = new LongOpenHashSet();
		for (Place place : best.values()) {
			next.put(place.at(), place.piece());
			taken.add(place.at());
		}
		for (Piece piece : singles) {
			if (best.containsKey(piece.home) || !next.containsKey(piece.home)) {
				continue;
			}
			// The stretch passed it over: next to where it would be.
			Place closest = null;
			double least = Double.MAX_VALUE;
			for (Place place : places) {
				double away = distance(place.piece().home, piece.home);
				if (away < least && !taken.contains(place.at())) {
					least = away;
					closest = place;
				}
			}
			if (closest != null) {
				next.put(closest.at(), piece);
				taken.add(closest.at());
			}
		}
	}

	private static double distance(long a, long b) {
		return BlockPos.of(a).distSqr(BlockPos.of(b));
	}

	private Piece plainNear(Piece single) {
		for (int away = 1; away <= deep; away++) {
			for (Direction direction : new Direction[]{up.getOpposite(), up, up.getClockWise(up.getAxis() == Direction.Axis.X ? Direction.Axis.Y : Direction.Axis.X), up.getCounterClockWise(up.getAxis() == Direction.Axis.X ? Direction.Axis.Y : Direction.Axis.X)}) {
				Piece piece = homes.get(BlockPos.of(single.home).relative(direction, away).asLong());
				if (piece != null && !piece.single) {
					return piece;
				}
			}
		}
		return new Piece(Long.MIN_VALUE, 0.0, 0, false, Blocks.STONE.defaultBlockState());
	}

	/**
	 * How thick the stretch is: a bell while it is short, and something like a rope once it is long, with a mound as its
	 * foot that is as high as the ground rises with it.
	 *
	 * @param rope how thick it stays, however long it gets
	 * @param leans the middle of the mound for every height
	 */
	private record Outline(double whole, double neck, double rope, double skirt, double top, Vec3[] leans) {
		/** How thick the slender part is this far along. */
		double slender(double at) {
			double left = Mth.clamp(whole - at, 0.0, whole);
			double bell = neck * 2.0 / Math.PI * Math.acos(Math.sqrt(Mth.clamp(at / whole, 0.0, 1.0)));
			return Math.max(THINNEST, Math.max(bell, rope * Math.min(1.0, Math.sqrt(left / (rope * 5.0)))));
		}

		/** How far the mound reaches out at this height. */
		double foot(double height) {
			double fall = Math.min(0.36 * skirt, 0.3 * top);
			return height > top ? 0.0 : skirt * Math.exp(-height / fall) * (1.0 - height / top);
		}
	}

	private double fromMiddle(BlockPos pos, Vec3 middle) {
		Vec3 from = Vec3.atCenterOf(pos).subtract(middle);
		return Math.hypot(from.dot(east), from.dot(south));
	}

	/** How high the mound is over this place. */
	private double mound(BlockPos pos, Outline outline) {
		for (int height = MAX_RISE; height > 0; height--) {
			if (fromMiddle(pos, outline.leans[height]) <= outline.foot(height - 0.5)) {
				return height;
			}
		}
		return 0.0;
	}

	/** Which part of the old ground is shown this far under a surface that has risen by so much. */
	private double drawnOut(double under, double risen) {
		return Mth.clamp(deep * under / (risen + deep), 0.0, deep);
	}

	private int countWithin(double width) {
		int low = 0;
		int high = pieces.size();
		while (low < high) {
			int middle = (low + high) / 2;
			if (pieces.get(middle).across < width) {
				low = middle + 1;
			} else {
				high = middle;
			}
		}
		return low;
	}

	private boolean canFill(BlockPos pos, LongSet occupied) {
		long packed = pos.asLong();
		if (homes.containsKey(packed)) {
			return false; // counted as ground
		}
		if (shape.containsKey(packed) || riderAt.containsKey(packed)) {
			return !occupied.contains(packed);
		}
		return ground.canFill(pos, occupied);
	}

	// --- moving the blocks ------------------------------------------------------------------------

	/** Someone may have changed the block since it was put there. */
	private void check(Piece piece, long packed) {
		BlockPos pos = BlockPos.of(packed);
		BlockState there = level.getBlockState(pos);
		if (there != piece.stateAt(packed)) {
			piece.state = Ground.isOpen(there) ? Blocks.AIR.defaultBlockState() : there;
		}
		if (piece.single) {
			piece.data = ground.dataAt(pos);
		}
	}

	private void apply(Long2ObjectOpenHashMap<Piece> next, List<Place> places, Long2DoubleOpenHashMap nextAlong, double nextWhole, Steps steps) {
		// Every place that shows something else from now on.
		LongArrayList changed = new LongArrayList();
		for (var entry : next.long2ObjectEntrySet()) {
			Piece now = entry.getValue() == NOTHING ? null : entry.getValue();
			if (at(entry.getLongKey()) != now) {
				changed.add(entry.getLongKey());
			}
		}
		for (long packed : shape.keySet()) {
			if (!next.containsKey(packed) && at(packed) != homes.get(packed)) {
				changed.add(packed);
			}
		}
		for (long packed : changed) {
			Piece piece = at(packed);
			if (piece != null && (piece.single || piece.home == packed)) {
				check(piece, packed);
			}
		}

		shape = next;
		// The end grows and shrinks block by block.
		double longer = nextWhole - whole;
		for (long packed : changed) {
			if (longer > 1.0 && nextAlong.containsKey(packed)) {
				steps.add(packed, (nextAlong.get(packed) - whole) / longer);
			} else if (longer < -1.0 && along.containsKey(packed) && !nextAlong.containsKey(packed)) {
				steps.add(packed, (whole - along.get(packed)) / -longer);
			}
		}
		along = nextAlong;
		whole = nextWhole;

		// Everything on top that has to move, or is in the way, gets out first.
		Long2ObjectLinkedOpenHashMap<BlockState> writes = new Long2ObjectLinkedOpenHashMap<>();
		Long2ObjectOpenHashMap<Place> tops = new Long2ObjectOpenHashMap<>();
		for (Place place : places) {
			long column = column(BlockPos.of(place.piece().home));
			Place other = tops.get(column);
			if (other == null || place.depth() < other.depth() || place.depth() == other.depth() && place.height() > other.height()) {
				tops.put(column, place);
			}
		}
		List<Load> riding = new ArrayList<>();
		for (Load load : loads) {
			Place on = next.containsKey(load.on.home) ? tops.get(column(BlockPos.of(load.on.home))) : null;
			long at = on == null ? load.on.home : on.at();
			if (load.at != at) {
				load.at = at;
				riding.add(load);
				for (Rider rider : load.riders) {
					takeOff(rider, writes);
				}
			}
		}
		for (long packed : changed) {
			Rider rider = riderAt.get(packed);
			if (rider != null) {
				takeOff(rider, writes);
			}
		}

		for (long packed : changed) {
			Piece piece = at(packed);
			if (piece == null) {
				writes.put(packed, under(packed));
				continue;
			}
			if (!homes.containsKey(packed) && !background.containsKey(packed)) {
				BlockState there = writes.containsKey(packed) ? writes.get(packed) : level.getBlockState(BlockPos.of(packed));
				background.put(packed, there.getFluidState().createLegacyBlock());
			}
			writes.put(packed, piece.stateAt(packed));
			if (piece.single) {
				piece.at = packed;
			}
		}
		for (Load load : riding) {
			Piece on = at(load.at);
			for (Rider rider : load.riders) {
				BlockPos place = BlockPos.of(load.at).offset(rider.offset);
				rider.at = place;
				// Flowers only stay on the ground they grew on.
				boolean stays = on != null && (!Ground.isOpen(rider.state) || on.state.is(load.on.state.getBlock()));
				if (!rider.state.isAir() && stays && isFree(place, writes)) {
					rider.inWorld = true;
					riderAt.put(place.asLong(), rider);
					writes.put(place.asLong(), rider.state);
					if (longer > 1.0 && along.containsKey(load.at)) {
						steps.add(place.asLong(), (along.get(load.at) - whole + longer) / longer);
					}
				}
			}
		}

		writes.forEach((packed, state) -> {
			BlockPos pos = BlockPos.of(packed);
			if (level.getBlockState(pos) != state) {
				level.setBlock(pos, state, QUIET);
			}
		});
		for (Piece piece : singles) {
			if (piece.data != null) {
				ground.load(BlockPos.of(piece.at), piece.data);
				piece.data = null;
			}
		}
		for (Load load : riding) {
			for (Rider rider : load.riders) {
				if (rider.inWorld && rider.data != null) {
					ground.load(rider.at, rider.data);
					rider.data = null;
				}
			}
		}
	}

	private void takeOff(Rider rider, Long2ObjectLinkedOpenHashMap<BlockState> writes) {
		if (!rider.inWorld) {
			return;
		}
		BlockState there = level.getBlockState(rider.at);
		if (!there.is(rider.state.getBlock())) {
			rider.state = Blocks.AIR.defaultBlockState(); // someone took it
		} else {
			rider.state = there;
			rider.data = ground.dataAt(rider.at);
			writes.put(rider.at.asLong(), Blocks.AIR.defaultBlockState());
		}
		rider.inWorld = false;
		riderAt.remove(rider.at.asLong());
	}

	private boolean isFree(BlockPos pos, Long2ObjectLinkedOpenHashMap<BlockState> writes) {
		if (level.isOutsideBuildHeight(pos) || !ground.isLoaded(pos.getX(), pos.getZ()) || at(pos.asLong()) != null || riderAt.containsKey(pos.asLong())) {
			return false;
		}
		BlockState there = writes.containsKey(pos.asLong()) ? writes.get(pos.asLong()) : level.getBlockState(pos);
		return there.isAir();
	}

	/** What is left where a piece was. */
	private BlockState under(long packed) {
		Piece home = homes.get(packed);
		if (home != null) {
			return (home.flooded ? Blocks.WATER : Blocks.AIR).defaultBlockState();
		}
		return background.getOrDefault(packed, Blocks.AIR.defaultBlockState());
	}

	/** Finds a place for what was covered, and drops what cannot stay where it is now. */
	void finish() {
		for (Load load : loads) {
			for (Rider rider : load.riders) {
				if (rider.state.isAir()) {
					continue;
				}
				if (!rider.inWorld && !Ground.isOpen(rider.state)) {
					BlockPos place = rider.at;
					for (int i = 0; i < 160 && !level.getBlockState(place).isAir(); i++) {
						place = place.above();
					}
					if (level.isOutsideBuildHeight(place)) {
						ground.drop(rider.id, rider.state, rider.data, rider.at);
						continue;
					}
					level.setBlock(place, rider.state, QUIET);
					if (rider.data != null) {
						ground.load(place, rider.data);
					}
					rider.at = place;
					rider.inWorld = true;
				}
			}
		}
		for (Load load : loads) {
			if (load.at == load.on.home) {
				continue;
			}
			for (Rider rider : load.riders) {
				BlockState there = level.getBlockState(rider.at);
				if (rider.inWorld && !there.isAir() && there.is(rider.state.getBlock()) && !there.canSurvive(level, rider.at)) {
					if (Ground.isOpen(there)) {
						level.setBlock(rider.at, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
					} else {
						level.destroyBlock(rider.at, true);
					}
				}
			}
		}
		// Water next to a new hollow flows in.
		for (var entry : shape.long2ObjectEntrySet()) {
			if (entry.getValue() != NOTHING) {
				continue;
			}
			for (Direction direction : Direction.values()) {
				BlockPos side = BlockPos.of(entry.getLongKey()).relative(direction);
				FluidState fluid = level.getFluidState(side);
				if (!fluid.isEmpty()) {
					level.scheduleTick(side, fluid.getType(), fluid.getType().getTickDelay(level));
				}
			}
		}
	}
}

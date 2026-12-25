package dev.g1ee.hearthandheritage.worldheart;

import dev.g1ee.hearthandheritage.network.GrabMovesPayload;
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
	/** Blocks that move at most this far are seen sliding there. */
	private static final double SLIDE = 2.5;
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
		/** Whether it could be seen before the last change. */
		boolean seen = true;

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
	private final List<Gap> gaps = new ArrayList<>();
	private final Long2ObjectOpenHashMap<Piece> homes = new Long2ObjectOpenHashMap<>();
	/** The blocks that there is only one of. */
	private final List<Piece> singles = new ArrayList<>();
	/** How far out the surface is in every column. */
	private final Long2IntOpenHashMap tops = new Long2IntOpenHashMap();
	/** What is shown where. Places of the old ground that are not in here are as they were. */
	private Long2ObjectOpenHashMap<Piece> shape = new Long2ObjectOpenHashMap<>();
	private @Nullable Spine spine;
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

		Spine(Vec3 from, Vec3 bend, Vec3 to, Vec3 right, int steps) {
			points = new Vec3[steps + 1];
			ways = new Vec3[steps + 1];
			rights = new Vec3[steps + 1];
			along = new double[steps + 1];
			for (int i = 0; i <= steps; i++) {
				double t = (double) i / steps;
				points[i] = from.scale((1 - t) * (1 - t)).add(bend.scale(2 * t * (1 - t))).add(to.scale(t * t));
				along[i] = i == 0 ? 0.0 : along[i - 1] + points[i].distanceTo(points[i - 1]);
			}
			for (int i = 0; i <= steps; i++) {
				ways[i] = points[Math.min(steps, i + 1)].subtract(points[Math.max(0, i - 1)]).normalize();
				right = right.subtract(ways[i].scale(right.dot(ways[i]))).normalize();
				rights[i] = right;
			}
		}

		double whole() {
			return along[along.length - 1];
		}

		/** @param part how far along, from 0 to 1 */
		BlockPos at(double part, double x, double y) {
			double way = Mth.clamp(part, 0.0, 1.0) * whole();
			int i = Arrays.binarySearch(along, way);
			i = Math.min(along.length - 1, i < 0 ? -i - 1 : i);
			return BlockPos.containing(points[i].add(rights[i].scale(x)).add(ways[i].cross(rights[i]).scale(y)));
		}
	}

	/** A place in the new shape, and the block that belongs there. */
	private record Place(long at, Piece piece, double height, double depth, BlockPos from) {
	}

	/**
	 * Stretches the ground to this end.
	 *
	 * @param volume how many blocks the slender part gets
	 */
	void stretch(Vec3 end, double radius, double volume, LongSet occupied, List<GrabMovesPayload.Move> moves) {
		Vec3 pull = end.subtract(anchor);
		double length = pull.length();
		if (length < 0.7) {
			if (!shape.isEmpty()) {
				apply(new Long2ObjectOpenHashMap<>(), List.of(), moves);
				spine = null;
				raised = 0;
			}
			return;
		}

		// It leaves the ground straight and then bends over to the end.
		Vec3 bend = anchor.add(pull.scale(0.35)).add(outward.scale(length * 0.35));
		Spine line = new Spine(anchor, bend, end, east, (int) Math.ceil(length * 1.7));
		double whole = line.whole();
		double neck = Math.min(radius * 0.9, Math.sqrt(volume / (Math.PI * BELL * whole)));
		// The further it is pulled, the more ground around is drawn in.
		double width = Math.min(widest, Math.max(radius * WIDTH_PER_RADIUS + length * WIDTH_PER_LENGTH, neck * 1.9));
		double skirt = Math.max(width * 0.5, Math.min(neck * 1.15, width * 0.55));
		Outline outline = new Outline(whole, neck, skirt, width, deep);

		// Where it rises over the old surface.
		Vec3[] leans = new Vec3[MAX_RISE + 1];
		for (int height = 0, i = 0; height <= MAX_RISE; height++) {
			while (i < line.points.length - 1 && line.points[i + 1].subtract(anchor).dot(outward) < height && line.points[i + 1].subtract(line.points[i]).dot(outward) > 0.0) {
				i++;
			}
			leans[height] = line.points[i];
		}
		List<Place> raisedPlaces = new ArrayList<>();
		LongOpenHashSet rising = new LongOpenHashSet();
		for (Gap gap : gaps) {
			BlockPos pos = BlockPos.of(gap.at());
			double height = gap.height() - 0.5;
			Vec3 from = Vec3.atCenterOf(pos).subtract(leans[gap.height()]);
			double at = Math.hypot(from.dot(east), from.dot(south)) / (1.0 + 0.1 * gap.noise());
			if (height <= whole && at <= outline.wide(height) && canFill(pos, occupied) && rising.add(gap.at())) {
				double depth = outline.depth(at, height);
				Piece piece = under(pos, depth);
				if (piece != null) {
					raisedPlaces.add(new Place(gap.at(), piece, height, depth, pos));
				}
			}
		}
		for (int i = 0; i < line.points.length; i++) {
			Vec3 middle = line.points[i];
			Vec3 way = line.ways[i];
			Vec3 right = line.rights[i];
			Vec3 other = way.cross(right);
			double wide = outline.slender(line.along[i]);
			double reach = wide * 1.12 + 0.6;
			for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(middle.subtract(reach, reach, reach)), BlockPos.containing(middle.add(reach, reach, reach)))) {
				double fromX = pos.getX() + 0.5 - middle.x;
				double fromY = pos.getY() + 0.5 - middle.y;
				double fromZ = pos.getZ() + 0.5 - middle.z;
				double forward = fromX * way.x + fromY * way.y + fromZ * way.z;
				if (Math.abs(forward) > 0.7) {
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
					double depth = outline.depth(at, height);
					Piece piece = under(BlockPos.containing(anchor.add(east.scale(x)).add(south.scale(y))), depth);
					rising.add(pos.asLong());
					if (piece != null) {
						raisedPlaces.add(new Place(pos.asLong(), piece, height, depth, before(height / whole, x, y)));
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
			Piece piece = pieces.get(i);
			double dip = dip(piece, inner, width);
			sinks[i] = dip < 0.02 ? Double.MAX_VALUE : (piece.depth - 0.5 + 0.35 * piece.noise) / dip;
			low += dip < 0.02 ? 0 : 1;
		}
		if (raisedPlaces.size() > low) {
			// Not enough ground around to feed it: the tip stays shorter.
			raisedPlaces.sort(Comparator.comparingDouble(Place::height));
			raisedPlaces.subList(low, raisedPlaces.size()).clear();
		}
		int sunk = raisedPlaces.size();
		double[] order = sinks.clone();
		Arrays.sort(order);
		double level = sunk == 0 ? 0.0 : order[sunk - 1];
		Long2ObjectOpenHashMap<Piece> next = new Long2ObjectOpenHashMap<>(count + sunk);
		List<Place> places = new ArrayList<>(raisedPlaces);
		int down = 0;
		for (int i = 0; i < count; i++) {
			Piece piece = pieces.get(i);
			if (down < sunk && sinks[i] <= level) {
				down++;
				next.put(piece.home, NOTHING);
				continue;
			}
			double depth;
			if (piece.across <= inner) {
				depth = outline.depth(piece.across, 0.5 - piece.depth);
			} else {
				// What is left of it is drawn thinner.
				double gone = Math.min(deep - 1.0, level * dip(piece, inner, width));
				depth = Math.max(0.0, deep * (piece.depth - 0.5 - gone) / (deep - gone));
			}
			if (Mth.floor(depth) == piece.depth - 1 && piece.depth > 1 && !piece.single) {
				continue; // as it was
			}
			BlockPos home = BlockPos.of(piece.home);
			Piece shown = find(home, out(home) + piece.depth - 1 - Mth.floor(depth));
			places.add(new Place(piece.home, shown == null ? piece : shown, 0.5 - piece.depth, depth, home));
		}
		for (Place place : places) {
			next.put(place.at(), place.piece());
		}
		keepSingles(places, next);
		apply(next, places, moves);
		spine = line;
		raised = sunk;
	}

	private static double dip(Piece piece, double inner, double width) {
		double x = (piece.across - inner) / (width - inner);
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

	/** Where this spot of the ground was in the last shape. */
	private BlockPos before(double part, double x, double y) {
		if (spine != null) {
			for (double in = 1.0; in > 0.1; in -= 0.3) {
				BlockPos pos = spine.at(part, x * in, y * in);
				if (at(pos.asLong()) != null) {
					return pos;
				}
			}
		}
		return BlockPos.containing(anchor.add(east.scale(x)).add(south.scale(y)).add(outward.scale(part * (spine == null ? 0.0 : spine.whole()))));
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
	 * The outline of the stretched sheet, cut through its middle: a slender bell that flares out into its foot, and
	 * then the ground around.
	 */
	private static final class Outline {
		private static final double STEP = 0.5;
		private final double whole;
		private final double neck;
		private final double[] across;
		private final double[] height;
		private final double[] wide;
		/** From 0 on a gentle slope to 1 on a cliff. */
		private final double[] steep;
		private final int deep;
		/** The nearest point for every place, by whole blocks. */
		private final short[] nearest;
		private final int columns;

		Outline(double whole, double neck, double skirt, double width, int deep) {
			this.deep = deep;
			this.whole = whole;
			this.neck = neck;
			double fall = Math.min(0.36 * skirt, 0.3 * whole);
			int up = Mth.ceil(whole / STEP);
			int out = Mth.ceil(Math.max(0.0, width - skirt) / STEP) + 1;
			wide = new double[up + 1];
			across = new double[up + out + 1];
			height = new double[up + out + 1];
			for (int i = 0; i <= up; i++) {
				double at = Math.min(whole, i * STEP);
				double bell = neck * 2.0 / Math.PI * Math.acos(Math.sqrt(at / whole));
				wide[i] = Math.max(THINNEST, bell + Math.max(0.0, skirt - neck) * Math.exp(-at / fall) * (1.0 - at / whole));
				across[up - i] = i == up ? 0.0 : wide[i];
				height[up - i] = at;
			}
			for (int i = 1; i <= out; i++) {
				across[up + i] = wide[0] + i * STEP;
			}
			steep = new double[across.length];
			for (int i = 0; i < across.length; i++) {
				int from = Math.max(0, i - 2);
				int to = Math.min(across.length - 1, i + 2);
				double slope = (height[from] - height[to]) / Math.max(1.0E-3, across[to] - across[from]);
				steep[i] = Mth.clamp((slope - 1.5) / 0.4, 0.0, 1.0);
			}
			columns = Mth.ceil(width) + 4;
			int rows = Mth.ceil(whole) + deep + 3;
			nearest = new short[columns * rows];
			for (int row = 0; row < rows; row++) {
				for (int column = 0; column < columns; column++) {
					nearest[row * columns + column] = (short) nearest(column + 0.5, row - deep + 0.5, 0, across.length, 2);
				}
			}
		}

		double wide(double at) {
			int i = (int) (at / STEP);
			return i >= wide.length - 1 ? wide[wide.length - 1] : Mth.lerp(at / STEP - i, wide[i], wide[i + 1]);
		}

		/** Without its foot, which has to follow the ground instead of sticking out over it. */
		double slender(double at) {
			double foot = Mth.clamp((at - 3.0) / (MAX_RISE - 5.0), 0.0, 1.0);
			return Math.max(THINNEST, Mth.lerp(foot, neck * 2.0 / Math.PI * Math.acos(Math.sqrt(Mth.clamp(at / whole, 0.0, 1.0))), wide(at)));
		}

		private int nearest(double x, double y, int from, int to, int step) {
			int best = from;
			double least = Double.MAX_VALUE;
			for (int i = from; i < to; i += step) {
				double away = Mth.square(across[i] - x) + Mth.square(height[i] - y);
				if (away < least) {
					least = away;
					best = i;
				}
			}
			return best;
		}

		/**
		 * How far down the old ground the block for this place was. Where it is steep that goes by the height on the
		 * whole, so that the layers show in its sides like in a cliff. Where it is not, by how far the surface is above,
		 * like on any hill.
		 */
		double depth(double x, double y) {
			int column = Math.min(columns - 1, (int) x);
			int row = Mth.clamp(Mth.floor(y) + deep, 0, nearest.length / columns - 1);
			int about = nearest[row * columns + column];
			int best = nearest(x, y, Math.max(0, about - 3), Math.min(across.length, about + 4), 1);
			double top = height[best];
			for (int i = best; i > 0 && across[i] > x; i--) {
				top = height[i - 1];
			}
			double below = Mth.clamp((top - y) / (top + deep), 0.0, 1.0);
			double fromTip = Mth.clamp((whole - y) / (whole + deep), 0.0, 1.0);
			return deep * Mth.lerp(steep[best], below, fromTip);
		}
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

	/** The closest place on the way out of the ground where there was a block already, or null if it was right here or too far away. */
	private @Nullable BlockPos start(Place place) {
		if (homes.containsKey(place.at())) {
			return null;
		}
		BlockPos.MutableBlockPos from = place.from().mutable();
		for (int i = 0; i < 48; i++) {
			if (at(from.asLong()) != null) {
				// Any further and it would come loose from the blocks around it on the way.
				return from.distSqr(BlockPos.of(place.at())) > SLIDE * SLIDE ? null : from.immutable();
			}
			from.move(up.getOpposite());
		}
		return null;
	}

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

	private void apply(Long2ObjectOpenHashMap<Piece> next, List<Place> places, List<GrabMovesPayload.Move> moves) {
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

		// Where each block comes from, as far as anyone can see it.
		List<BlockPos> starts = new ArrayList<>(places.size());
		for (Place place : places) {
			starts.add(start(place));
		}
		shape = next;
		for (int i = 0; i < places.size(); i++) {
			long to = places.get(i).at();
			BlockPos from = starts.get(i);
			Piece piece = at(to);
			if (from != null && from.asLong() != to && piece != null && !piece.state.isAir() && isOutside(to)) {
				moves.add(new GrabMovesPayload.Move(++lastId, from, BlockPos.of(to), piece.stateAt(to)));
			}
		}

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
					rider.seen = rider.inWorld;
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
				BlockPos before = rider.at;
				rider.at = place;
				// Flowers only stay on the ground they grew on.
				boolean stays = on != null && (!Ground.isOpen(rider.state) || on.state.is(load.on.state.getBlock()));
				if (!rider.state.isAir() && stays && isFree(place, writes)) {
					rider.inWorld = true;
					riderAt.put(place.asLong(), rider);
					writes.put(place.asLong(), rider.state);
					if (rider.seen && !(Ground.isOpen(rider.state) && before.distSqr(place) > 9.0)) {
						moves.add(new GrabMovesPayload.Move(rider.id, before, place, rider.state));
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

	/** Whether the block in this place can be seen. */
	private boolean isOutside(long packed) {
		for (Direction direction : Direction.values()) {
			long side = BlockPos.offset(packed, direction);
			if (at(side) == null && (homes.containsKey(side) || !level.getBlockState(BlockPos.of(side)).canOcclude())) {
				return true;
			}
		}
		return false;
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

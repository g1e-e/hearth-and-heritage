package dev.g1ee.hearthandheritage.heritage.artifice;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.FrontAndTop;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BellAttachType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.block.state.properties.RedstoneSide;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Moves a selected block (or a whole multiblock) to a look target as if the player had placed it
 * there, swapping whatever occupies the destination back into the original cells. The placement is
 * <em>forced</em>: nothing checks whether the block can stand, fit or survive there.
 *
 * <h2>Placement and the property rule</h2>
 * The oriented state comes from the block's own {@code getStateForPlacement} with a
 * {@link BlockPlaceContext} rebuilt from the look (hit block, face, exact hit point, and the player's
 * view rotation), so logs get their axis, slabs their half, stairs and directional blocks their
 * facing, and modded blocks (vertical slabs...) run their own logic. If that returns null (the block
 * would refuse that spot), the original state is used, its orientation adapted to the clicked face
 * where it has an obvious one (wall-mounted facing, attach face), and it is placed anyway.
 * <p>
 * Every property of the original state is then copied onto that state <em>unless placement owns it</em>.
 * Placement owns only what orients, attaches or connects the block to its surroundings:
 * <ul>
 *   <li>values of type {@link Direction} (facing), axis, {@link Half}, {@link DoubleBlockHalf},
 *       {@link SlabType}, {@link ChestType}, {@link BedPart}, {@link AttachFace},
 *       {@link DoorHingeSide}, {@link StairsShape}, {@link RailShape}, {@link FrontAndTop},
 *       {@link WallSide}, {@link RedstoneSide}, {@link BellAttachType};</li>
 *   <li>{@code rotation} (signs, banners, skulls), {@code hanging}, {@code attached},
 *       {@code in_wall} and the side connections ({@code north/east/south/west/up/down}), which the
 *       shape update recomputes;</li>
 *   <li>the block's own fluid (vanilla {@code waterlogged}, or any {@link LiquidBlockContainer}
 *       fluidlogging reported by {@link BlockState#getFluidState()}): the moved block is placed
 *       without that fluid; the origin keeps it as a source. If the destination already has a fluid,
 *       placement still follows that destination fluid, as before.</li>
 *   <li>any other enum property that placement set to something other than its default (catches
 *       modded orientation enums).</li>
 * </ul>
 * Everything else is the block's own data and comes from the original, exactly: leaves keep
 * {@code persistent} and {@code distance} (natural leaves still decay), cauldron level, cake bites,
 * crop age, candles, note pitch, furnace lit, powered, open, and so on. Block entity NBT is saved and
 * loaded back unchanged.
 *
 * <h2>Multiblocks</h2>
 * The primary part is placed as above. The structure is turned by the horizontal rotation between the
 * original and the placed facing; every other part keeps its relative offset (rotated) and its own
 * state (rotated), and inherits shared placement-owned values from the primary (door hinge...). Cells
 * the structure lands on are swapped back into the matching original cells.
 *
 * <h2>Safety and updates</h2>
 * The cells are changed with drop suppression and block entity side effects skipped, so nothing drops
 * and no container spills during the move itself. Afterwards every written block gets a shape update
 * pass and both ends get normal block updates (neighbours, comparators, neighbour shape updates), and
 * any written block that still cannot survive where it is breaks the vanilla way, with its drops.
 * This applies equally to the moved blocks and the swapped-back ones, so an invalid placement (a torch
 * in mid-air, a door with no floor) simply pops. Only things that cannot be forced are refused:
 * unbreakable blocks and portals (never moved, in either direction), a foreign multiblock that the
 * swap would tear apart, and a target outside the world. A refusal restores the touched cells exactly.
 */
final class CompassBlockMover {
	private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS
			| Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;
	private static final int QUIET_NO_PLACE = QUIET | Block.UPDATE_SKIP_ON_PLACE;
	private static final int UPDATE_LIMIT = 511;

	private static final Set<String> OWNED_NAMES = Set.of(
			"rotation", "waterlogged", "hanging", "attached", "in_wall",
			"north", "east", "south", "west", "up", "down");
	private static final Set<Class<?>> OWNED_TYPES = Set.of(
			Direction.class, Direction.Axis.class, Half.class, DoubleBlockHalf.class, SlabType.class,
			ChestType.class, BedPart.class, AttachFace.class, DoorHingeSide.class, StairsShape.class,
			RailShape.class, FrontAndTop.class, WallSide.class, RedstoneSide.class, BellAttachType.class);

	enum Result {
		MOVED,
		/** The selected block is gone (air now). */
		GONE,
		/** A selected part is unbreakable or a portal. */
		IMMOVABLE,
		/** A destination cell holds an unbreakable block or a portal. */
		BLOCKED,
		/** The target is outside the world (or the move failed unexpectedly and was rolled back). */
		CANNOT_PLACE,
		/** A destination cell holds part of a multiblock that would be torn apart. */
		SPLIT
	}

	record Outcome(Result result, @Nullable BlockState subject, @Nullable BlockState other) {
	}

	/** One captured cell: level, position, state and block entity NBT (if any). */
	private record Cell(ServerLevel level, BlockPos pos, BlockState state, @Nullable CompoundTag tag, List<BlockPos> structure) {
		static Cell capture(ServerLevel level, BlockPos pos) {
			BlockState state = level.getBlockState(pos);
			BlockEntity entity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
			CompoundTag tag = entity != null ? entity.saveWithoutMetadata(level.registryAccess()) : null;
			return new Cell(level, pos.immutable(), state, tag, state.isAir() ? List.of(pos.immutable()) : CompassStructures.cells(level, pos));
		}

		/** Air or a plain fluid: nothing to swap back. */
		boolean empty() {
			return this.state.isAir() || this.state.getBlock() instanceof LiquidBlock;
		}

		Key key() {
			return new Key(this.level, this.pos);
		}
	}

	private record Key(ServerLevel level, BlockPos pos) {
	}

	private CompassBlockMover() {
	}

	/** The cell a block placed from this look lands in, like vanilla (a replaceable clicked block is replaced). */
	static BlockPos targetCell(ServerLevel level, @Nullable ServerPlayer player, CompassState.SavedLook look) {
		if (look.miss()) {
			return look.blockPos();
		}
		BlockHitResult hit = new BlockHitResult(look.location(), look.face(), look.blockPos(), false);
		BlockPlaceContext probe = new BlockPlaceContext(level, player, InteractionHand.MAIN_HAND, ItemStack.EMPTY, hit) {
		};
		return probe.getClickedPos();
	}

	/**
	 * Moves the structure containing {@code selected} in {@code sourceLevel} to the look target in
	 * {@code destLevel}, forced (see the class comment).
	 */
	static Outcome move(ServerPlayer player, ServerLevel sourceLevel, BlockPos selected, ServerLevel destLevel,
			CompassState.SavedLook look) {
		BlockState selectedState = sourceLevel.getBlockState(selected);
		if (selectedState.isAir()) {
			return new Outcome(Result.GONE, null, null);
		}
		List<BlockPos> partPositions = CompassStructures.cells(sourceLevel, selected);
		List<Cell> parts = new ArrayList<>(partPositions.size());
		for (BlockPos p : partPositions) {
			Cell cell = Cell.capture(sourceLevel, p);
			if (CompassStructures.isImmovable(sourceLevel, p, cell.state)) {
				return new Outcome(Result.IMMOVABLE, cell.state, null);
			}
			parts.add(cell);
		}
		Cell anchor = parts.get(0);

		BlockPos target = targetCell(destLevel, player, look);
		if (!destLevel.isInsideBuildHeight(target) || !destLevel.getWorldBorder().isWithinBounds(target)) {
			return new Outcome(Result.CANNOT_PLACE, anchor.state, null);
		}

		// Offsets of every part from the primary part, and the layouts for each possible horizontal turn.
		List<BlockPos> offsets = new ArrayList<>(parts.size());
		boolean horizontalLayout = false;
		for (Cell part : parts) {
			BlockPos offset = part.pos.subtract(anchor.pos);
			offsets.add(offset);
			horizontalLayout |= offset.getX() != 0 || offset.getZ() != 0;
		}
		List<Rotation> rotations = horizontalLayout ? List.of(Rotation.values()) : List.of(Rotation.NONE);

		// Capture everything that might be touched: the parts and every candidate destination cell.
		Map<Key, Cell> captured = new LinkedHashMap<>();
		for (Cell part : parts) {
			captured.put(part.key(), part);
		}
		for (Rotation rotation : rotations) {
			for (BlockPos offset : offsets) {
				BlockPos pos = target.offset(offset.rotate(rotation));
				Key key = new Key(destLevel, pos);
				if (!captured.containsKey(key) && destLevel.isInsideBuildHeight(pos)) {
					captured.put(key, Cell.capture(destLevel, pos));
				}
			}
		}

		// Clear (quietly, no drops, no spills, no onPlace) so the placement sees free space, like a
		// player placing into empty cells. Immovable cells are never touched.
		List<Cell> cleared = new ArrayList<>();
		try {
			for (Cell cell : captured.values()) {
				if (!cell.empty() && !CompassStructures.isImmovable(cell.level, cell.pos, cell.state)) {
					cell.level.setBlock(cell.pos, cell.state.getFluidState().createLegacyBlock(), QUIET_NO_PLACE);
					cleared.add(cell);
				}
			}
			Outcome outcome = place(player, parts, offsets, anchor, target, destLevel, look, captured);
			if (outcome.result() != Result.MOVED) {
				restore(cleared);
			}
			return outcome;
		} catch (RuntimeException e) {
			HearthAndHeritage.LOGGER.error("Recovery compass move failed; restoring {} cells", cleared.size(), e);
			restore(cleared);
			return new Outcome(Result.CANNOT_PLACE, anchor.state, null);
		}
	}

	private static Outcome place(ServerPlayer player, List<Cell> parts, List<BlockPos> offsets, Cell anchor, BlockPos target,
			ServerLevel destLevel, CompassState.SavedLook look, Map<Key, Cell> captured) {
		BlockState placed = placementState(player, destLevel, anchor.state, target, look);
		if (placed == null) {
			// The block would refuse this spot: place it anyway, turned to the clicked face where that is obvious.
			placed = adaptOrientation(anchor.state, look);
		}

		Rotation rotation = Rotation.NONE;
		if (parts.size() > 1) {
			Direction from = horizontalFacing(anchor.state);
			Direction to = horizontalFacing(placed);
			if (from != null && to != null) {
				rotation = rotationBetween(from, to);
			}
		}

		// Destination cells, final states.
		int n = parts.size();
		List<BlockPos> dest = new ArrayList<>(n);
		List<BlockState> finals = new ArrayList<>(n);
		for (int i = 0; i < n; i++) {
			BlockPos pos = target.offset(offsets.get(i).rotate(rotation));
			if (!destLevel.isInsideBuildHeight(pos) || !destLevel.getWorldBorder().isWithinBounds(pos)) {
				return new Outcome(Result.CANNOT_PLACE, anchor.state, null);
			}
			dest.add(pos);
		}
		if (n == 1) {
			finals.add(withoutCarriedFluid(merge(placed, anchor.state), destLevel.getFluidState(dest.get(0))));
		} else {
			BlockState primary = sharePlacement(anchor.state.rotate(rotation), placed, anchor.state, anchor.state, true);
			finals.add(withoutCarriedFluid(primary, destLevel.getFluidState(dest.get(0))));
			for (int i = 1; i < n; i++) {
				BlockState part = sharePlacement(parts.get(i).state.rotate(rotation), placed, anchor.state, parts.get(i).state, false);
				finals.add(withoutCarriedFluid(part, destLevel.getFluidState(dest.get(i))));
			}
		}

		// What is in the way: only unbreakable/portal blocks and foreign multiblocks that would be split.
		Set<Key> sourceKeys = new HashSet<>();
		for (Cell part : parts) {
			sourceKeys.add(part.key());
		}
		Set<Key> destKeys = new HashSet<>();
		for (BlockPos pos : dest) {
			destKeys.add(new Key(destLevel, pos));
		}
		for (int i = 0; i < n; i++) {
			Key key = new Key(destLevel, dest.get(i));
			if (sourceKeys.contains(key)) {
				continue;
			}
			Cell occupant = Objects.requireNonNull(captured.get(key));
			if (occupant.empty()) {
				continue;
			}
			if (CompassStructures.isImmovable(destLevel, occupant.pos, occupant.state)) {
				return new Outcome(Result.BLOCKED, anchor.state, occupant.state);
			}
			for (BlockPos member : occupant.structure) {
				Key memberKey = new Key(destLevel, member);
				if (!destKeys.contains(memberKey) && !sourceKeys.contains(memberKey)) {
					return new Outcome(Result.SPLIT, anchor.state, occupant.state);
				}
			}
		}
		// Pair displaced occupants with freed original cells, in part order.
		List<Cell> displaced = new ArrayList<>();
		List<Cell> freed = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			Key destKey = new Key(destLevel, dest.get(i));
			if (!sourceKeys.contains(destKey)) {
				displaced.add(Objects.requireNonNull(captured.get(destKey)));
			}
			if (!destKeys.contains(parts.get(i).key())) {
				freed.add(parts.get(i));
			}
		}

		// Cells that were cleared for the placement probe but are not used: put them back as they were.
		Set<Key> used = new HashSet<>(sourceKeys);
		used.addAll(destKeys);
		List<Cell> unused = new ArrayList<>();
		for (Cell cell : captured.values()) {
			if (!used.contains(cell.key()) && !cell.empty() && !CompassStructures.isImmovable(cell.level, cell.pos, cell.state)) {
				unused.add(cell);
			}
		}
		restore(unused);

		// Write the structure and the swapped occupants (still quiet), then their block entity NBT.
		List<Key> written = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			destLevel.setBlock(dest.get(i), finals.get(i), QUIET);
			written.add(new Key(destLevel, dest.get(i)));
		}
		for (int k = 0; k < displaced.size(); k++) {
			Cell occupant = displaced.get(k);
			Cell into = freed.get(k);
			if (!occupant.empty()) {
				into.level.setBlock(into.pos, occupant.state, QUIET);
				written.add(into.key());
			} else {
				// Vacated origin: keep the fluid that was in the moved block, as a source.
				BlockState leftover = leftoverFluid(into.state);
				if (!leftover.isAir()) {
					into.level.setBlock(into.pos, leftover, QUIET);
				}
			}
		}
		for (int i = 0; i < n; i++) {
			loadTag(destLevel, dest.get(i), parts.get(i).tag);
		}
		for (int k = 0; k < displaced.size(); k++) {
			Cell occupant = displaced.get(k);
			if (!occupant.empty()) {
				loadTag(freed.get(k).level, freed.get(k).pos, occupant.tag);
			}
		}

		// Let each written block fit its new neighbours (fence connections, chest pairing...).
		for (Key key : written) {
			refreshShape(key.level(), key.pos());
		}

		// Normal block updates at both ends: neighbours, comparators, neighbour shapes.
		Map<Key, BlockState> before = new LinkedHashMap<>();
		for (Cell part : parts) {
			before.put(part.key(), part.state);
		}
		for (BlockPos pos : dest) {
			Key key = new Key(destLevel, pos);
			before.putIfAbsent(key, Objects.requireNonNull(captured.get(key)).state);
		}
		for (Map.Entry<Key, BlockState> entry : before.entrySet()) {
			notifyChanged(entry.getKey().level(), entry.getKey().pos(), entry.getValue());
		}

		// Forced placement: whatever still cannot survive where it landed breaks the vanilla way, with drops
		// (covers blocks that only check support in a scheduled tick or not on neighbour updates at all).
		for (Key key : written) {
			breakIfUnsupported(key.level(), key.pos());
		}

		SoundType sound = finals.get(0).getSoundType();
		destLevel.playSound(null, dest.get(0), sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
		return new Outcome(Result.MOVED, anchor.state, null);
	}

	/** The oriented state for the primary part from the block's own placement logic, or null if it returns none. */
	private static @Nullable BlockState placementState(ServerPlayer player, ServerLevel level, BlockState original, BlockPos target, CompassState.SavedLook look) {
		Block block = original.getBlock();
		Item item = block.asItem();
		ItemStack stack = item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
		BlockHitResult hit = new BlockHitResult(look.location(), look.face(), target, false);
		BlockPlaceContext context = new BlockPlaceContext(level, player, InteractionHand.MAIN_HAND, stack, hit) {
		};

		// Placement reads the player's view (facing, axis, sign rotation...): replay the saved look.
		float yRot = player.getYRot();
		float xRot = player.getXRot();
		float yHeadRot = player.getYHeadRot();
		float yRotO = player.yRotO;
		float xRotO = player.xRotO;
		try {
			player.setYRot(look.yRot());
			player.setXRot(look.xRot());
			player.setYHeadRot(look.yRot());
			player.yRotO = look.yRot();
			player.xRotO = look.xRot();
			return block.getStateForPlacement(context);
		} catch (RuntimeException e) {
			HearthAndHeritage.LOGGER.warn("Recovery compass: placement of {} threw, keeping its original orientation", block, e);
			return null;
		} finally {
			player.setYRot(yRot);
			player.setXRot(xRot);
			player.setYHeadRot(yHeadRot);
			player.yRotO = yRotO;
			player.xRotO = xRotO;
		}
	}

	/** Best-effort orientation when placement returned nothing: face the clicked side (wall-mounted style). */
	private static BlockState adaptOrientation(BlockState original, CompassState.SavedLook look) {
		BlockState result = original;
		Direction face = look.face();
		if (result.hasProperty(BlockStateProperties.ATTACH_FACE)) {
			AttachFace attach = face == Direction.UP ? AttachFace.FLOOR : face == Direction.DOWN ? AttachFace.CEILING : AttachFace.WALL;
			result = result.setValue(BlockStateProperties.ATTACH_FACE, attach);
		}
		if (face.getAxis().isHorizontal() && result.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
			result = result.setValue(BlockStateProperties.HORIZONTAL_FACING, face);
		}
		return result;
	}

	/** Single block: the placed state plus every non-placement-owned property of the original. */
	static BlockState merge(BlockState placed, BlockState original) {
		BlockState result = placed;
		BlockState defaults = placed.getBlock().defaultBlockState();
		for (Property<?> property : original.getProperties()) {
			if (placed.hasProperty(property) && !placementOwned(property, placed, defaults)) {
				result = copy(result, original, property);
			}
		}
		return result;
	}

	/**
	 * Multiblock part: its own (rotated) state, plus the primary's placement-owned values that this
	 * part shares with the primary (same value originally): door hinge, powered, open and similar.
	 * Orientation comes only from the rotation; structural properties never change.
	 */
	private static BlockState sharePlacement(BlockState rotated, BlockState placed, BlockState originalPrimary, BlockState originalPart, boolean primary) {
		BlockState result = rotated;
		BlockState defaults = placed.getBlock().defaultBlockState();
		if (!placed.is(rotated.getBlock())) {
			return result;
		}
		for (Property<?> property : placed.getProperties()) {
			if (!result.hasProperty(property) || CompassStructures.STRUCTURAL.contains(property) || isOrientation(property)) {
				continue;
			}
			if (property == BlockStateProperties.WATERLOGGED && !primary) {
				continue;
			}
			if (!placementOwned(property, placed, defaults)) {
				continue;
			}
			if (primary || (originalPrimary.hasProperty(property) && originalPart.hasProperty(property)
					&& originalPrimary.getValue(property).equals(originalPart.getValue(property)))) {
				result = copy(result, placed, property);
			}
		}
		return result;
	}

	/**
	 * The block travelling to a new cell, without the fluid it carried, then adjusted for any fluid
	 * already in the destination (so a move into water is still waterlogged, as before).
	 */
	private static BlockState withoutCarriedFluid(BlockState state, FluidState destFluid) {
		return withFluid(withoutFluid(state), destFluid);
	}

	/**
	 * Strips any contained fluid from a moved block: the vanilla {@code waterlogged} flag, and
	 * anything else {@link BlockState#getFluidState()} / {@link LiquidBlockContainer} would report.
	 * There is no generic property for modded fluidlogging beyond {@code waterlogged}; those blocks
	 * typically already report empty once the flag is cleared.
	 */
	private static BlockState withoutFluid(BlockState state) {
		if (state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED)) {
			state = state.setValue(BlockStateProperties.WATERLOGGED, false);
		}
		return state;
	}

	/** Source-block form of any fluid this state contains, or air if there is none. */
	private static BlockState leftoverFluid(BlockState state) {
		FluidState fluid = state.getFluidState();
		if (fluid.isEmpty()) {
			return Blocks.AIR.defaultBlockState();
		}
		FluidState source = fluid.isSource() ? fluid : fluid.getType().defaultFluidState();
		return source.createLegacyBlock();
	}

	private static BlockState withFluid(BlockState state, FluidState fluid) {
		if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
			return state.setValue(BlockStateProperties.WATERLOGGED, fluid.is(Fluids.WATER) && fluid.isSource());
		}
		return state;
	}

	private static boolean placementOwned(Property<?> property, BlockState placed, BlockState defaults) {
		if (OWNED_NAMES.contains(property.getName()) || OWNED_TYPES.contains(property.getValueClass())) {
			return true;
		}
		// A modded orientation enum that placement set; booleans and numbers (persistent, lit, age, level...) are data.
		return property.getValueClass().isEnum() && !placed.getValue(property).equals(defaults.getValue(property));
	}

	/** Direction/axis/rotation-like: for multiblocks these come only from the structure rotation. */
	private static boolean isOrientation(Property<?> property) {
		Class<?> type = property.getValueClass();
		return type == Direction.class || type == Direction.Axis.class || type == FrontAndTop.class || property.getName().equals("rotation");
	}

	private static <T extends Comparable<T>> BlockState copy(BlockState into, BlockState from, Property<T> property) {
		return into.setValue(property, from.getValue(property));
	}

	private static @Nullable Direction horizontalFacing(BlockState state) {
		if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
			return state.getValue(BlockStateProperties.HORIZONTAL_FACING);
		}
		if (state.hasProperty(BlockStateProperties.FACING)) {
			Direction facing = state.getValue(BlockStateProperties.FACING);
			return facing.getAxis().isHorizontal() ? facing : null;
		}
		return null;
	}

	private static Rotation rotationBetween(Direction from, Direction to) {
		for (Rotation rotation : Rotation.values()) {
			if (rotation.rotate(from) == to) {
				return rotation;
			}
		}
		return Rotation.NONE;
	}

	private static void loadTag(ServerLevel level, BlockPos pos, @Nullable CompoundTag tag) {
		if (tag == null) {
			return;
		}
		BlockEntity entity = level.getBlockEntity(pos);
		if (entity == null) {
			HearthAndHeritage.LOGGER.warn("Recovery compass: no block entity at {} to receive its data", pos);
			return;
		}
		entity.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
		entity.setChanged();
		BlockState state = level.getBlockState(pos);
		level.sendBlockUpdated(pos, state, state, Block.UPDATE_ALL);
	}

	/** Puts captured cells back exactly (state and block entity NBT), without side effects. */
	private static void restore(List<Cell> cells) {
		for (Cell cell : cells) {
			cell.level.setBlock(cell.pos, cell.state, QUIET_NO_PLACE);
		}
		for (Cell cell : cells) {
			loadTag(cell.level, cell.pos, cell.tag);
		}
	}

	/** Breaks a block that cannot stand where it is, the vanilla way (drops, block entity spill, updates). */
	private static void breakIfUnsupported(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.isAir() || state.canSurvive(level, pos)) {
			return;
		}
		BlockEntity entity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
		Block.dropResources(state, level, pos, entity);
		level.setBlock(pos, state.getFluidState().createLegacyBlock(), Block.UPDATE_ALL);
	}

	private static void refreshShape(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.isAir()) {
			return;
		}
		BlockState updated = Block.updateFromNeighbourShapes(state, level, pos);
		if (updated == state) {
			return;
		}
		if (updated.isAir() || !updated.is(state.getBlock())) {
			// It cannot stay here (lost its support): break it the vanilla way, with its drops.
			BlockEntity entity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
			Block.dropResources(state, level, pos, entity);
			level.setBlock(pos, updated, Block.UPDATE_ALL);
		} else {
			level.setBlock(pos, updated, QUIET);
		}
	}

	/** The block updates a normal {@code setBlock(..., UPDATE_ALL)} would have sent for this change. */
	private static void notifyChanged(ServerLevel level, BlockPos pos, BlockState oldState) {
		BlockState newState = level.getBlockState(pos);
		level.updateNeighborsAt(pos, oldState.getBlock());
		level.neighborChanged(pos, newState.getBlock(), null);
		if (newState.hasAnalogOutputSignal()) {
			level.updateNeighbourForOutputSignal(pos, newState.getBlock());
		}
		int flags = Block.UPDATE_CLIENTS;
		oldState.updateIndirectNeighbourShapes(level, pos, flags, UPDATE_LIMIT);
		newState.updateNeighbourShapes(level, pos, flags, UPDATE_LIMIT);
		newState.updateIndirectNeighbourShapes(level, pos, flags, UPDATE_LIMIT);
	}
}

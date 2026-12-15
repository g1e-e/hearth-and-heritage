package dev.g1ee.hearthandheritage.heritage.artifice;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.List;
import java.util.Set;

/**
 * Which cells belong together when the recovery compass selects or moves a block, and which blocks
 * it may never touch. Generic, property-based detection, so modded blocks that reuse these vanilla
 * properties are covered too:
 * <ul>
 *   <li>{@code half=lower/upper} ({@link DoubleBlockHalf}): doors, tall flowers and grass, large
 *       ferns, tall seagrass, small dripleaf, pitcher plants; parts stacked vertically.</li>
 *   <li>{@code part=foot/head} ({@link BedPart}) with a horizontal {@code facing}: beds.</li>
 *   <li>{@code type=left/right} ({@link ChestType}) with a horizontal {@code facing}: double chests,
 *       trapped chests and copper chests.</li>
 *   <li>Extended pistons and sticky pistons: base plus head.</li>
 * </ul>
 * Each part is only joined when the neighbour really is the matching other half of the same block.
 * The first cell returned is the primary part (the one a player would place: lower half, bed foot,
 * piston base; for chests the half that was selected).
 */
final class CompassStructures {
	/** Properties that tie parts of one structure together; never taken from a placement context. */
	static final Set<Property<?>> STRUCTURAL = Set.of(
			BlockStateProperties.DOUBLE_BLOCK_HALF,
			BlockStateProperties.BED_PART,
			BlockStateProperties.CHEST_TYPE
	);

	private CompassStructures() {
	}

	static List<BlockPos> cells(BlockGetter level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.isAir()) {
			return List.of(pos);
		}
		Block block = state.getBlock();

		if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
			boolean lower = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER;
			BlockPos other = lower ? pos.above() : pos.below();
			BlockState otherState = level.getBlockState(other);
			if (otherState.is(block) && otherState.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
					&& otherState.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
				return lower ? List.of(pos, other) : List.of(other, pos);
			}
			return List.of(pos);
		}

		if (state.hasProperty(BlockStateProperties.BED_PART) && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
			Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
			boolean foot = state.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT;
			BlockPos other = foot ? pos.relative(facing) : pos.relative(facing.getOpposite());
			BlockState otherState = level.getBlockState(other);
			if (otherState.is(block) && otherState.hasProperty(BlockStateProperties.BED_PART)
					&& otherState.getValue(BlockStateProperties.BED_PART) != state.getValue(BlockStateProperties.BED_PART)
					&& otherState.getValue(BlockStateProperties.HORIZONTAL_FACING) == facing) {
				return foot ? List.of(pos, other) : List.of(other, pos);
			}
			return List.of(pos);
		}

		if (state.hasProperty(BlockStateProperties.CHEST_TYPE) && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
			ChestType type = state.getValue(BlockStateProperties.CHEST_TYPE);
			if (type != ChestType.SINGLE) {
				Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
				// Same rule as ChestBlock.getConnectedDirection.
				Direction toPartner = type == ChestType.LEFT ? facing.getClockWise() : facing.getCounterClockWise();
				BlockPos other = pos.relative(toPartner);
				BlockState otherState = level.getBlockState(other);
				if (otherState.is(block) && otherState.hasProperty(BlockStateProperties.CHEST_TYPE)
						&& otherState.getValue(BlockStateProperties.CHEST_TYPE) == type.getOpposite()
						&& otherState.getValue(BlockStateProperties.HORIZONTAL_FACING) == facing) {
					return List.of(pos, other);
				}
			}
			return List.of(pos);
		}

		if (block instanceof PistonBaseBlock && state.getValue(PistonBaseBlock.EXTENDED)) {
			Direction facing = state.getValue(PistonBaseBlock.FACING);
			BlockPos head = pos.relative(facing);
			BlockState headState = level.getBlockState(head);
			if (headState.getBlock() instanceof PistonHeadBlock && headState.getValue(PistonHeadBlock.FACING) == facing) {
				return List.of(pos, head);
			}
			return List.of(pos);
		}
		if (block instanceof PistonHeadBlock) {
			Direction facing = state.getValue(PistonHeadBlock.FACING);
			BlockPos base = pos.relative(facing.getOpposite());
			BlockState baseState = level.getBlockState(base);
			if (baseState.getBlock() instanceof PistonBaseBlock && baseState.getValue(PistonBaseBlock.EXTENDED)
					&& baseState.getValue(PistonBaseBlock.FACING) == facing) {
				return List.of(base, pos);
			}
			return List.of(pos);
		}
		return List.of(pos);
	}

	/** Unbreakable (destroy speed &lt; 0: bedrock, barriers, command blocks, moving pistons...) or a portal. */
	static boolean isImmovable(BlockGetter level, BlockPos pos, BlockState state) {
		if (state.isAir()) {
			return false;
		}
		Block block = state.getBlock();
		return state.getDestroySpeed(level, pos) < 0.0F
				|| state.is(BlockTags.PORTALS)
				|| block instanceof NetherPortalBlock
				|| block instanceof EndPortalBlock
				|| block instanceof EndGatewayBlock
				|| state.is(Blocks.END_PORTAL_FRAME)
				|| state.is(Blocks.MOVING_PISTON);
	}

	/** True if any cell of the structure at {@code pos} is immovable. */
	static boolean structureImmovable(BlockGetter level, BlockPos pos) {
		for (BlockPos cell : cells(level, pos)) {
			if (isImmovable(level, cell, level.getBlockState(cell))) {
				return true;
			}
		}
		return false;
	}
}

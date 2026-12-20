package dev.g1ee.hearthandheritage.heritage.artifice;

import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbitConfig;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.BeaconOrbits;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.Magnetism;
import dev.g1ee.hearthandheritage.heritage.artifice.beacon.Orbiter;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Beacon Artifice ability.
 * <ul>
 *   <li>Left click: looking at a magnetic block within block interaction range picks it up (no drops)
 *       and it starts orbiting; otherwise one item from a random magnetic stack in the normal hotbar
 *       (slots 0-8) starts orbiting; otherwise nothing. Nothing either when every loop is full.</li>
 *   <li>Left click's item fallback only runs with the "Pick up items" toggle on ({@link BeaconSettings}).</li>
 *   <li>Right click (hold): the shared {@link ArtificeLineAbility} made of the player's orbiting blocks
 *       (each placed block consumes one and is permanent; {@link BeaconServer#launchBlock}).</li>
 *   <li>Orbiters ({@link BeaconServer}): damage living things they touch, destroy other players'
 *       and mobs' projectiles, persist, drop on death, return to the inventory when the beacon leaves
 *       the Artifice hotbar.</li>
 * </ul>
 * Magnetic items: {@link Magnetism}. Tunables: {@link BeaconOrbitConfig}.
 */
final class BeaconEffect implements ArtificeItemEffect {
	@Override
	public void onAttack(ServerPlayer player, ArtificeLook look) {
		BeaconOrbits orbits = BeaconServer.orbitsOrCreate(player);
		if (orbits.isFull()) {
			return;
		}
		Vec3 entryFrom = null;
		Orbiter orbiter = pickUpBlock(player, look);
		if (orbiter != null) {
			BlockHitResult hit = RecoveryCompassEffect.lookedAtBlock(player, look);
			entryFrom = hit == null ? null : Vec3.atCenterOf(hit.getBlockPos());
		}
		if (orbiter == null && BeaconSettings.isPickUpItems(player)) {
			orbiter = takeFromHotbar(player);
		}
		if (orbiter != null) {
			BeaconServer.addOrbiter(player, orbiter, entryFrom);
		}
	}

	@Override
	public void onUse(ServerPlayer player, ArtificeLook look) {
		// Right click is driven by ArtificeCameraPayload (hold), see ArtificeLineAbility.
	}

	/** Right click (hold): a line of the player's orbiting blocks, placed for good. */
	static final ArtificeLineAbility LINE = new ArtificeLineAbility(new ArtificeLineAbility.Material() {
		@Override
		public boolean hasMore(ServerPlayer player) {
			return BeaconServer.blockOrbiterCount(player) > 0;
		}

		@Override
		public Result place(ServerLevel level, ServerPlayer player, BlockPos cell) {
			return BeaconServer.launchBlock(level, player, cell);
		}
	}, BeaconOrbitConfig.LINE_DAMAGE_PER_BLOCK, BeaconOrbitConfig.LINE_MAX_BLOCKS);

	@Override
	public @Nullable ArtificeLineAbility line() {
		return LINE;
	}

	@Override
	public void onInactive(ServerPlayer player) {
		LINE.stopIfOwn(player);
	}

	/** The looked-at magnetic block, removed from the world (no drops), or null. */
	private static @Nullable Orbiter pickUpBlock(ServerPlayer player, ArtificeLook look) {
		BlockHitResult hit = RecoveryCompassEffect.lookedAtBlock(player, look);
		if (hit == null) {
			return null;
		}
		ServerLevel level = (ServerLevel) player.level();
		BlockPos pos = hit.getBlockPos();
		if (!level.isLoaded(pos) || !player.isWithinBlockInteractionRange(pos, 1.0)) {
			return null;
		}
		BlockState state = level.getBlockState(pos);
		if (!Magnetism.isMagnetic(state) || state.getDestroySpeed(level, pos) < 0.0F
				|| ArtificeLineAbility.isTemporary(level, pos)
				|| !level.mayInteract(player, pos) || player.blockActionRestricted(level, pos, player.gameMode())) {
			return null;
		}
		ItemStack itemForm = new ItemStack(state.getBlock().asItem());
		if (itemForm.isEmpty()) {
			return null;
		}

		// Container contents spill where the block was (or are discarded when spilling is off).
		BlockEntity blockEntity = level.getBlockEntity(pos);
		if (blockEntity instanceof Container container) {
			if (BeaconOrbitConfig.SPILL_CONTAINER_CONTENTS) {
				Containers.dropContents(level, pos, container);
			}
			container.clearContent();
		}

		// The other half of a two-block block (door, tall plant) goes too, without dropping anything.
		if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
			boolean lower = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER;
			BlockPos partnerPos = lower ? pos.above() : pos.below();
			BlockState partner = level.getBlockState(partnerPos);
			if (partner.is(state.getBlock()) && partner.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
					&& partner.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
				level.setBlock(partnerPos, level.getFluidState(partnerPos).createLegacyBlock(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
				if (!lower) {
					state = partner; // keep (and render) the lower half
				}
			}
		}

		// The other part of a bed goes too.
		if (state.hasProperty(BlockStateProperties.BED_PART) && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
			Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
			boolean foot = state.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT;
			BlockPos partnerPos = foot ? pos.relative(facing) : pos.relative(facing.getOpposite());
			BlockState partner = level.getBlockState(partnerPos);
			if (partner.is(state.getBlock()) && partner.hasProperty(BlockStateProperties.BED_PART)
					&& partner.getValue(BlockStateProperties.BED_PART) != state.getValue(BlockStateProperties.BED_PART)) {
				level.setBlock(partnerPos, level.getFluidState(partnerPos).createLegacyBlock(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
			}
		}

		// Break particles and the block's own break sound (vanilla's destroy-block level event), then remove.
		level.levelEvent(2001, pos, Block.getId(state));
		level.setBlock(pos, level.getFluidState(pos).createLegacyBlock(), Block.UPDATE_ALL);
		level.gameEvent(player, GameEvent.BLOCK_DESTROY, pos);

		BlockState stored = state.hasProperty(BlockStateProperties.WATERLOGGED) ? state.setValue(BlockStateProperties.WATERLOGGED, false) : state;
		return new Orbiter(itemForm, stored);
	}

	/** One item from a random magnetic stack in hotbar slots 0-8, or null. */
	private static @Nullable Orbiter takeFromHotbar(ServerPlayer player) {
		Inventory inventory = player.getInventory();
		List<Integer> candidates = new ArrayList<>();
		for (int i = 0; i < Inventory.getSelectionSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			if (Magnetism.isMagnetic(stack) && !ArtificeView.isView(stack)) {
				candidates.add(i);
			}
		}
		if (candidates.isEmpty()) {
			return null;
		}
		int slot = candidates.get(player.getRandom().nextInt(candidates.size()));
		ItemStack stack = inventory.getItem(slot);
		ItemStack one = stack.copyWithCount(1);
		stack.shrink(1);
		inventory.setChanged();
		return new Orbiter(one, null);
	}
}

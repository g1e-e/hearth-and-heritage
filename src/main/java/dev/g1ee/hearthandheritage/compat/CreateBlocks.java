package dev.g1ee.hearthandheritage.compat;

import com.zurrtum.create.AllBlocks;
import com.zurrtum.create.AllClientHandle;
import com.zurrtum.create.Create;
import com.zurrtum.create.api.behaviour.interaction.ConductorBlockInteractionBehavior;
import com.zurrtum.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.zurrtum.create.api.behaviour.movement.MovementBehaviour;
import com.zurrtum.create.api.connectivity.ConnectivityHandler;
import com.zurrtum.create.api.contraption.storage.fluid.MountedFluidStorage;
import com.zurrtum.create.api.contraption.storage.item.MountedItemStorage;
import com.zurrtum.create.content.contraptions.AbstractContraptionEntity;
import com.zurrtum.create.content.contraptions.Contraption;
import com.zurrtum.create.content.contraptions.ControlledContraptionEntity;
import com.zurrtum.create.content.contraptions.MountedStorageManager;
import com.zurrtum.create.content.contraptions.actors.trainControls.ControlsBlock;
import com.zurrtum.create.content.contraptions.bearing.ClockworkBearingBlockEntity;
import com.zurrtum.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.zurrtum.create.content.contraptions.behaviour.MovementContext;
import com.zurrtum.create.content.contraptions.piston.LinearActuatorBlockEntity;
import com.zurrtum.create.content.fluids.tank.FluidTankBlock;
import com.zurrtum.create.content.fluids.tank.FluidTankBlockEntity;
import com.zurrtum.create.content.fluids.tank.storage.FluidTankMountedStorage;
import com.zurrtum.create.content.logistics.vault.ItemVaultBlock;
import com.zurrtum.create.content.logistics.vault.ItemVaultBlockEntity;
import com.zurrtum.create.content.trains.bogey.AbstractBogeyBlock;
import com.zurrtum.create.content.trains.entity.Carriage;
import com.zurrtum.create.content.trains.entity.CarriageContraption;
import com.zurrtum.create.content.trains.entity.CarriageContraptionEntity;
import com.zurrtum.create.content.trains.entity.Train;
import com.zurrtum.create.content.trains.station.GlobalStation;
import com.zurrtum.create.content.trains.track.TrackBlock;
import com.zurrtum.create.content.trains.track.TrackBlockEntity;
import com.zurrtum.create.content.trains.track.TrackPropagator;
import com.zurrtum.create.infrastructure.fluids.FluidStack;
import com.zurrtum.create.infrastructure.packet.s2c.RemoveTrainPacket;
import dev.g1ee.hearthandheritage.mixin.create.CarriageContraptionAccessor;
import dev.g1ee.hearthandheritage.mixin.create.ContraptionAccessor;
import dev.g1ee.hearthandheritage.mixin.create.ControlledContraptionEntityAccessor;
import dev.g1ee.hearthandheritage.mixin.create.MountedStorageManagerAccessor;
import dev.g1ee.hearthandheritage.network.ContraptionBlocksTakenPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Create's contraptions: whatever bearings, pistons, pulleys, gantries and minecarts move, and train carriages.
 * Each is an entity that holds its blocks in a map. Blocks come out one by one while the rest keeps moving.
 */
final class CreateBlocks {
	/** Contraptions that lost blocks since the last {@link #finish}, and which. */
	private static final Map<AbstractContraptionEntity, Set<BlockPos>> TOUCHED = new LinkedHashMap<>();

	private CreateBlocks() {
	}

	private record Block(AbstractContraptionEntity entity, StructureBlockInfo info, Vec3 at, UnaryOperator<Vec3> toWorld) implements MovingBlocks.Found {
		@Override
		public BlockState state() {
			return info.state();
		}

		@Override
		public List<MovingBlocks.Piece> take() {
			if (!entity.isAlive() || entity.getContraption().getBlocks().get(info.pos()) != info) {
				return List.of();
			}
			return isBogey(info.state()) && entity instanceof CarriageContraptionEntity carriage
					? takeWheels(carriage.getCarriage().train, toWorld) : takeBlocks(entity, together(entity.getContraption(), info), toWorld);
		}
	}

	private static boolean isBogey(BlockState state) {
		return state.getBlock() instanceof AbstractBogeyBlock<?>;
	}

	/** Not a real block: it stands for the minecart that carries the contraption. */
	private static boolean isPlaceholder(BlockState state) {
		return state.isAir() || state.is(AllBlocks.MINECART_ANCHOR);
	}

	private static boolean isEmpty(Contraption contraption) {
		return contraption.getBlocks().values().stream().allMatch(info -> isPlaceholder(info.state()));
	}

	// --- finding ----------------------------------------------------------------------------------

	private interface EntityConsumer {
		void accept(AbstractContraptionEntity entity, MovingBlocks.Space space);
	}

	private static void forEachContraption(ServerLevel level, AABB area, EntityConsumer consumer) {
		Set<AbstractContraptionEntity> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (MovingBlocks.Space space : MovingBlocks.spaces(level, area)) {
			for (AbstractContraptionEntity entity : level.getEntitiesOfClass(AbstractContraptionEntity.class, space.area())) {
				// With Sable, a search in the world can also return what is inside its structures.
				if (space.area().intersects(entity.getBoundingBox()) && entity.isAlive() && entity.getContraption() != null && isReachable(entity) && seen.add(entity)) {
					consumer.accept(entity, space);
				}
			}
		}
	}

	/** A carriage halfway through a portal is in two worlds at once, and has to come out first. */
	private static boolean isReachable(AbstractContraptionEntity entity) {
		return !(entity instanceof CarriageContraptionEntity carriage) || carriage.getCarriage() != null && !carriage.getCarriage().presentInMultipleDimensions();
	}

	static void find(ServerLevel level, Vec3 center, double radius, Consumer<MovingBlocks.Found> found) {
		forEachContraption(level, AABB.ofSize(center, 2 * radius, 2 * radius, 2 * radius), (entity, space) -> {
			boolean wheels = entity instanceof CarriageContraptionEntity carriage && isStripped(carriage.getCarriage().train);
			for (StructureBlockInfo info : entity.getContraption().getBlocks().values()) {
				if (isPlaceholder(info.state()) || isBogey(info.state()) && !wheels) {
					continue;
				}
				Vec3 at = space.toWorld().apply(entity.toGlobalVector(Vec3.atCenterOf(info.pos()), 1.0F));
				if (at.distanceToSqr(center) <= radius * radius) {
					found.accept(new Block(entity, info, at, space.toWorld()));
				}
			}
		});
	}

	static MovingBlocks.@Nullable Found clip(ServerLevel level, Vec3 from, Vec3 to) {
		List<Block> hits = new ArrayList<>();
		forEachContraption(level, new AABB(from, to), (entity, space) -> {
			Vec3 start = entity.toLocalVector(space.fromWorld().apply(from), 1.0F);
			Vec3 end = entity.toLocalVector(space.fromWorld().apply(to), 1.0F);
			Contraption contraption = entity.getContraption();
			Block hit = BlockGetter.traverseBlocks(start, end, contraption, (c, pos) -> {
				StructureBlockInfo info = c.getBlocks().get(pos);
				if (info == null || isPlaceholder(info.state())) {
					return null;
				}
				BlockHitResult result = info.state().getShape(c.getContraptionWorld(), pos).clip(start, end, pos);
				return result == null ? null : new Block(entity, info, space.toWorld().apply(entity.toGlobalVector(result.getLocation(), 1.0F)), space.toWorld());
			}, c -> null);
			if (hit != null) {
				hits.add(hit);
			}
		});
		return hits.stream().min((a, b) -> Double.compare(a.at().distanceToSqr(from), b.at().distanceToSqr(from))).orElse(null);
	}

	// --- taking -----------------------------------------------------------------------------------

	/** What has to come out with this block: the rest of its tank or vault, or the other half of its door or bed. */
	private static Collection<StructureBlockInfo> together(Contraption contraption, StructureBlockInfo info) {
		var multiblocks = ((ContraptionAccessor) contraption).getCapturedMultiblocks();
		for (BlockPos controller : multiblocks.keySet()) {
			if (multiblocks.get(controller).stream().anyMatch(part -> part.pos().equals(info.pos()))) {
				return multiblocks.get(controller).stream().map(part -> contraption.getBlocks().get(part.pos())).filter(Objects::nonNull).toList();
			}
		}
		BlockState state = info.state();
		BlockPos other = null;
		if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
			other = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? info.pos().above() : info.pos().below();
		} else if (state.hasProperty(BlockStateProperties.BED_PART)) {
			Direction facing = state.getValue(BedBlock.FACING);
			other = info.pos().relative(state.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT ? facing : facing.getOpposite());
		}
		StructureBlockInfo half = other == null ? null : contraption.getBlocks().get(other);
		return half != null && half.state().is(state.getBlock()) ? List.of(info, half) : List.of(info);
	}

	private static List<MovingBlocks.Piece> takeBlocks(AbstractContraptionEntity entity, Collection<StructureBlockInfo> blocks, UnaryOperator<Vec3> toWorld) {
		ServerLevel level = (ServerLevel) entity.level();
		Contraption contraption = entity.getContraption();
		MountedStorageManager storage = contraption.getStorage();
		// A tank keeps all its fluid in one of its blocks. Split up, each gets its share.
		FluidStack fluid = FluidStack.EMPTY;
		for (StructureBlockInfo info : blocks) {
			if (storage.getFluids().storages.get(info.pos()) instanceof FluidTankMountedStorage tank && !tank.getFluid().isEmpty()) {
				fluid = tank.getFluid();
			}
		}
		int fluidLeft = fluid.getAmount();
		int blocksLeft = blocks.size();

		List<MovingBlocks.Piece> pieces = new ArrayList<>();
		for (StructureBlockInfo info : blocks) {
			stopActor(contraption, info.pos());
			Vec3 at = toWorld.apply(entity.toGlobalVector(Vec3.atCenterOf(info.pos()), 1.0F));
			CompoundTag data = info.nbt() == null ? null : info.nbt().copy();
			if (data != null) {
				joinLater(info.state(), data);
				BlockPos pos = BlockPos.containing(at);
				BlockEntity holder = BlockEntity.loadStatic(pos, info.state(), data, level.registryAccess());
				if (holder != null) {
					// While moving, contents are kept apart from the block. This puts them back in.
					holder.setLevel(level);
					storage.unmount(level, info, pos, holder);
					if (holder instanceof FluidTankBlockEntity tank && !fluid.isEmpty()) {
						int share = Math.ceilDiv(fluidLeft, blocksLeft);
						tank.getTankInventory().setFluid(share == 0 ? FluidStack.EMPTY : fluid.copyWithAmount(share));
						fluidLeft -= share;
					}
					data = holder.saveWithFullMetadata(level.registryAccess());
				}
			}
			blocksLeft--;
			dismount(entity, info.pos());
			forget(contraption, info.pos());
			TOUCHED.computeIfAbsent(entity, e -> new HashSet<>()).add(info.pos());
			pieces.add(new MovingBlocks.Piece(info.state(), data, at));
		}
		return pieces;
	}

	/** The tank or vault this was part of is no more: it is one of its own, until it looks for others around it. */
	static boolean joinLater(BlockState state, CompoundTag data) {
		if (!(state.getBlock() instanceof FluidTankBlock) && !(state.getBlock() instanceof ItemVaultBlock)) {
			return false;
		}
		data.remove("Controller");
		data.remove("LastKnownPos");
		data.putInt("Size", 1);
		data.putInt("Height", 1); // of a tank
		data.putInt("Length", 1); // of a vault
		data.putBoolean("Uninitialized", true);
		return true;
	}

	private static void stopActor(Contraption contraption, BlockPos pos) {
		var actor = contraption.getActorAt(pos);
		if (actor == null) {
			return;
		}
		MovementContext context = actor.getRight();
		MovementBehaviour behaviour = MovementBehaviour.REGISTRY.get(actor.getLeft().state());
		if (behaviour != null && context != null) {
			behaviour.stopMoving(context);
			behaviour.cancelStall(context);
		}
	}

	/** Whoever sits here gets up, and a smaller contraption that hangs on here is set down as blocks. */
	private static void dismount(AbstractContraptionEntity entity, BlockPos pos) {
		var smaller = ((ContraptionAccessor) entity.getContraption()).getStabilizedSubContraptions();
		for (Entity passenger : List.copyOf(entity.getPassengers())) {
			var bearing = smaller.get(passenger.getUUID());
			if (pos.equals(entity.getContraption().getSeatOf(passenger.getUUID())) || bearing != null && pos.equals(bearing.getPos())) {
				passenger.stopRiding();
				smaller.remove(passenger.getUUID());
			}
		}
	}

	/** The client's side of {@link #finish}. */
	static void forgetOnClient(Entity entity, List<BlockPos> blocks) {
		if (entity instanceof AbstractContraptionEntity moving && moving.getContraption() != null) {
			Contraption contraption = moving.getContraption();
			blocks.forEach(pos -> forget(contraption, pos));
			AllClientHandle.INSTANCE.resetClientContraption(contraption); // what it draws
			contraption.invalidateColliders();
		}
	}

	private static void forget(Contraption contraption, BlockPos pos) {
		contraption.getBlocks().remove(pos);
		contraption.getActors().removeIf(actor -> actor.getLeft().pos().equals(pos));
		contraption.getInteractors().remove(pos);
		contraption.getIsLegacy().removeBoolean(pos);
		((ContraptionAccessor) contraption).getUpdateTags().remove(pos);
		((ContraptionAccessor) contraption).getCapturedMultiblocks().values().removeIf(part -> part.pos().equals(pos));
		// The list of seats stays, because passengers are matched to them by index.
	}

	// --- trains -----------------------------------------------------------------------------------

	/** Whether nothing but wheels is left of the whole train. Until then they stay on the track. */
	private static boolean isStripped(Train train) {
		for (Carriage carriage : train.carriages) {
			CarriageContraptionEntity entity = carriage.anyAvailableEntity();
			if (entity == null || carriage.presentInMultipleDimensions() || entity.getContraption() == null
					|| !entity.getContraption().getBlocks().values().stream().allMatch(info -> isBogey(info.state()) || isPlaceholder(info.state()))) {
				return false;
			}
		}
		return true;
	}

	/** Takes the wheels of all carriages, which is the end of the train. */
	private static List<MovingBlocks.Piece> takeWheels(Train train, UnaryOperator<Vec3> toWorld) {
		List<MovingBlocks.Piece> pieces = new ArrayList<>();
		if (!isStripped(train)) {
			return pieces;
		}
		ServerLevel level = null;
		for (Carriage carriage : train.carriages) {
			CarriageContraptionEntity entity = carriage.anyAvailableEntity();
			level = (ServerLevel) entity.level();
			pieces.addAll(takeBlocks(entity, List.copyOf(entity.getContraption().getBlocks().values()), toWorld));
			TOUCHED.remove(entity);
			entity.discard();
		}
		GlobalStation station = train.getCurrentStation();
		if (station != null) {
			station.cancelReservation(train);
		}
		Create.RAILWAYS.removeTrain(train.id);
		if (level != null) {
			level.getServer().getPlayerList().broadcastAll(new RemoveTrainPacket(train));
		}
		return pieces;
	}

	/** Without its controls or driver, nobody drives the train from here any more. */
	private static void updateControls(CarriageContraption carriage) {
		boolean forward = false;
		boolean backward = false;
		carriage.blockConductors.replace(old -> false);
		for (StructureBlockInfo info : carriage.getBlocks().values()) {
			if (info.state().is(AllBlocks.TRAIN_CONTROLS)) {
				forward |= info.state().getValue(ControlsBlock.FACING) == carriage.getAssemblyDirection();
				backward |= info.state().getValue(ControlsBlock.FACING) == carriage.getAssemblyDirection().getOpposite();
			}
			if (MovingInteractionBehaviour.REGISTRY.get(info.state()) instanceof ConductorBlockInteractionBehavior conductor && conductor.isValidConductor(info.state())) {
				for (boolean first : new boolean[]{true, false}) {
					if (carriage.inControl(info.pos(), first ? carriage.getAssemblyDirection().getOpposite() : carriage.getAssemblyDirection())) {
						carriage.blockConductors.set(first, true);
					}
				}
			}
		}
		((CarriageContraptionAccessor) carriage).setForwardControls(forward);
		((CarriageContraptionAccessor) carriage).setBackwardControls(backward);
		carriage.conductorSeats.entrySet().removeIf(seat -> {
			seat.getValue().setFirst(carriage.inControl(seat.getKey(), carriage.getAssemblyDirection().getOpposite()));
			seat.getValue().setSecond(carriage.inControl(seat.getKey(), carriage.getAssemblyDirection()));
			return !carriage.getBlocks().containsKey(seat.getKey()) || !seat.getValue().getFirst() && !seat.getValue().getSecond();
		});
	}

	// --- catching up ------------------------------------------------------------------------------

	static void finish() {
		if (TOUCHED.isEmpty()) {
			return;
		}
		Map<AbstractContraptionEntity, Set<BlockPos>> touched = new LinkedHashMap<>(TOUCHED);
		TOUCHED.clear();
		touched.forEach((entity, taken) -> {
			if (!entity.isAlive()) {
				return;
			}
			Contraption contraption = entity.getContraption();
			removeStorage(contraption.getStorage(), taken);
			if (contraption instanceof CarriageContraption carriage) {
				updateControls(carriage);
			}
			contraption.invalidateColliders();
			ContraptionBlocksTakenPayload payload = new ContraptionBlocksTakenPayload(entity.getId(), List.copyOf(taken));
			PlayerLookup.tracking(entity).forEach(player -> ModNetworking.send(player, payload));
			if (isEmpty(contraption)) {
				dissolve(entity);
			}
		});
	}

	/** The manager's maps cannot be changed, only built anew. */
	private static void removeStorage(MountedStorageManager storage, Set<BlockPos> taken) {
		Map<BlockPos, MountedItemStorage> items = new LinkedHashMap<>(storage.getAllItemStorages());
		Map<BlockPos, MountedFluidStorage> fluids = new LinkedHashMap<>(storage.getFluids().storages);
		if (!(items.keySet().removeAll(taken) | fluids.keySet().removeAll(taken))) {
			return;
		}
		MountedStorageManagerAccessor access = (MountedStorageManagerAccessor) storage;
		List<Container> external = List.copyOf(access.getExternalHandlers()); // a chest minecart coupled to it
		access.callReset();
		items.forEach((pos, contents) -> access.addItems(contents, pos));
		fluids.forEach((pos, contents) -> access.addFluids(contents, pos));
		storage.initialize();
		external.forEach(storage::attachExternal);
	}

	/** Removes a contraption without blocks, and stops the block that was moving it. */
	private static void dissolve(AbstractContraptionEntity entity) {
		if (entity instanceof ControlledContraptionEntity controlled) {
			BlockPos controller = ((ControlledContraptionEntityAccessor) controlled).getControllerPos();
			if (controller != null && entity.level().isLoaded(controller)) {
				setDown(entity.level().getBlockEntity(controller));
			}
		}
		entity.disassemble();
	}

	/** If this block moves a contraption, turns that back into blocks. */
	private static void setDown(@Nullable BlockEntity controller) {
		switch (controller) {
			case MechanicalBearingBlockEntity bearing -> bearing.disassemble();
			case ClockworkBearingBlockEntity bearing -> bearing.disassemble();
			case LinearActuatorBlockEntity actuator -> actuator.disassemble();
			case null, default -> {
			}
		}
	}

	// --- Create's blocks in the world -------------------------------------------------------------

	static void beforeRemoval(ServerLevel level, BlockPos pos) {
		BlockEntity entity = level.getBlockEntity(pos);
		setDown(entity);
		switch (entity) {
			case FluidTankBlockEntity tank -> ConnectivityHandler.splitMulti(tank); // gives each block its share
			case ItemVaultBlockEntity vault -> ConnectivityHandler.splitMulti(vault);
			case TrackBlockEntity track -> {
				track.removeInboundConnections(true); // curves drop as items, like when the track is broken
				track.getConnections().clear();
			}
			case null, default -> {
			}
		}
	}

	static void afterRemoval(ServerLevel level, BlockPos pos, BlockState state) {
		if (state.getBlock() instanceof TrackBlock) {
			TrackPropagator.onRailRemoved(level, pos, state); // or trains would go on as if it was still there
		}
	}
}

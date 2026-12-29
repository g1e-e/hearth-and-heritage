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
import com.zurrtum.create.content.processing.burner.BlazeBurnerBlockEntity;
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
import com.zurrtum.create.content.trains.entity.TrainRelocator;
import com.zurrtum.create.content.trains.track.ITrackBlock;
import com.zurrtum.create.content.kinetics.base.KineticBlockEntity;
import com.zurrtum.create.foundation.blockEntity.SmartBlockEntity;
import com.zurrtum.create.content.trains.track.TrackBlockEntity;
import com.zurrtum.create.content.trains.track.TrackPropagator;
import com.zurrtum.create.infrastructure.fluids.FluidStack;
import com.zurrtum.create.infrastructure.packet.s2c.RemoveTrainPacket;
import dev.g1ee.hearthandheritage.mixin.create.BlazeBurnerBlockEntityAccessor;
import dev.g1ee.hearthandheritage.mixin.create.CarriageContraptionAccessor;
import dev.g1ee.hearthandheritage.mixin.create.ContraptionAccessor;
import dev.g1ee.hearthandheritage.mixin.create.ControlledContraptionEntityAccessor;
import dev.g1ee.hearthandheritage.mixin.create.MountedStorageManagerAccessor;
import dev.g1ee.hearthandheritage.network.ContraptionBlocksTakenPayload;
import dev.g1ee.hearthandheritage.network.ModNetworking;
import dev.g1ee.hearthandheritage.timefreeze.BoxSwap;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import dev.g1ee.hearthandheritage.timefreeze.FreezeSupport;
import dev.g1ee.hearthandheritage.timefreeze.FrozenBoxes;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Create's contraptions: whatever bearings, pistons, pulleys, gantries and minecarts move, and train carriages.
 * Each is an entity that holds its blocks in a map. Blocks come out one by one while the rest keeps moving.
 */
public final class CreateSupport implements FreezeSupport {
	/** Contraptions that lost blocks since the last {@link #finish}, and which. */
	private static final Map<AbstractContraptionEntity, Set<BlockPos>> TOUCHED = new LinkedHashMap<>();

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

	/** A carriage halfway through a portal is in two worlds at once, and has to come out first. */
	private static boolean isReachable(AbstractContraptionEntity entity) {
		return !(entity instanceof CarriageContraptionEntity carriage) || carriage.getCarriage() != null && !carriage.getCarriage().presentInMultipleDimensions();
	}

	/** A contraption and where it is: Sable's structures can have contraptions of their own. */
	private record Placed(AbstractContraptionEntity entity, UnaryOperator<Vec3> structure) {
		Vec3 toWorld(Vec3 local) {
			return structure.apply(entity.toGlobalVector(local, 1.0F));
		}

		Vec3 middle(BlockPos pos) {
			return toWorld(Vec3.atCenterOf(pos));
		}
	}

	private static List<Placed> contraptions(ServerLevel level, AABB area) {
		Map<AbstractContraptionEntity, Placed> found = new LinkedHashMap<>();
		for (Compat.Space space : Compat.spaces(level, area)) {
			for (AbstractContraptionEntity entity : level.getEntitiesOfClass(AbstractContraptionEntity.class, space.area())) {
				// With Sable, a search in the world can also return what is inside its structures.
				if (space.area().intersects(entity.getBoundingBox()) && entity.isAlive() && entity.getContraption() != null && isReachable(entity)) {
					found.putIfAbsent(entity, new Placed(entity, space.toWorld()));
				}
			}
		}
		return List.copyOf(found.values());
	}

	// --- standing still ---------------------------------------------------------------------------

	/** Bearings, pistons and pulleys count on, even when only what they move is inside a box. */
	@Override
	public void beforeTick(Level level, FrozenBoxes boxes) {
		for (FreezeBox box : boxes.all().values()) {
			for (ControlledContraptionEntity entity : level.getEntitiesOfClass(ControlledContraptionEntity.class, box.bounds())) {
				BlockPos controller = ((ControlledContraptionEntityAccessor) entity).getControllerPos();
				if (controller != null && TimeFreeze.isFrozen(entity)) {
					boxes.anchors().add(controller.asLong());
				}
			}
		}
	}

	/** One frozen carriage holds the whole train. */
	public static boolean isFrozen(Train train) {
		for (Carriage carriage : train.carriages) {
			CarriageContraptionEntity entity = carriage.anyAvailableEntity();
			if (entity != null && TimeFreeze.isFrozen(entity)) {
				return true;
			}
		}
		return false;
	}

	// --- swapping ---------------------------------------------------------------------------------

	/** What moves in one piece, together with what drives it. */
	private final Set<Entity> whole = Collections.newSetFromMap(new IdentityHashMap<>());
	/** Trains that move together with their tracks, and where their last wheel goes. */
	private final Map<Train, Rail> trains = new LinkedHashMap<>();
	/** Tracks that move, by where they were. */
	private final Map<BlockPos, BlockState> tracks = new LinkedHashMap<>();

	/** Tanks and vaults that are known to move in one piece, by their main block. Every block of one asks. */
	private final Set<BlockPos> uncut = new HashSet<>();

	private record Rail(BlockPos to, Vec3 ahead) {
	}

	/** How far all blocks of a contraption move, or null if not all move the same way. */
	private static @Nullable Vec3i step(BoxSwap swap, Placed contraption) {
		Vec3i common = null;
		for (StructureBlockInfo info : contraption.entity.getContraption().getBlocks().values()) {
			if (isPlaceholder(info.state())) {
				continue;
			}
			Vec3i step = swap.step(contraption.middle(info.pos()));
			if (step.equals(Vec3i.ZERO) || common != null && !common.equals(step)) {
				return null;
			}
			common = step;
		}
		return common;
	}

	private static boolean goes(BoxSwap swap, @Nullable BlockPos pos, Vec3i step) {
		return pos != null && pos.offset(step).equals(swap.moved(pos));
	}

	@Override
	public void prepare(BoxSwap swap) {
		whole.clear();
		trains.clear();
		tracks.clear();
		uncut.clear();
		ServerLevel level = swap.level();
		Set<Train> seen = new HashSet<>();
		for (Placed contraption : contraptions(level, swap.area())) {
			if (contraption.entity instanceof CarriageContraptionEntity carriage) {
				Train train = carriage.getCarriage().train;
				if (seen.add(train)) {
					Rail rail = rail(swap, train);
					if (rail != null) {
						trains.put(train, rail);
					}
				}
				if (trains.containsKey(train)) {
					continue;
				}
			} else {
				Vec3i step = step(swap, contraption);
				if (step != null && (!(contraption.entity instanceof ControlledContraptionEntity controlled)
						|| goes(swap, ((ControlledContraptionEntityAccessor) controlled).getControllerPos(), step))) {
					whole.add(contraption.entity);
					continue;
				}
			}
			take(swap, contraption);
		}
		for (Train train : seen) {
			if (!trains.containsKey(train) && isStripped(train)) {
				takeWheels(swap, train, false);
			}
		}
		for (BlockPos pos : swap.places()) {
			prepareBlock(swap, level, pos);
		}
		finish();
	}

	/** Gets a block ready that what it belongs to does not follow in one piece. */
	private void prepareBlock(BoxSwap swap, ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		BlockPos to = swap.moved(pos);
		if (state.getBlock() instanceof ITrackBlock && to != null) {
			tracks.put(pos, state);
		}
		if (!state.hasBlockEntity() || to == null) {
			return;
		}
		Vec3i step = to.subtract(pos);
		switch (level.getBlockEntity(pos)) {
			// Whatever it moves without being moved along is set down where it is.
			case MechanicalBearingBlockEntity bearing when !whole.contains(bearing.getMovedContraption()) -> bearing.disassemble();
			case ClockworkBearingBlockEntity bearing -> bearing.disassemble();
			case LinearActuatorBlockEntity actuator when !whole.contains(actuator.movedContraption) -> actuator.disassemble();
			case FluidTankBlockEntity tank when tank.getControllerBE() != null -> {
				FluidTankBlockEntity main = tank.getControllerBE();
				if (isCut(swap, main.getBlockPos(), main.getWidth(), main.getHeight(), main.getWidth(), step)) {
					ConnectivityHandler.splitMulti(main); // gives each block its share
				}
			}
			case ItemVaultBlockEntity vault when vault.getControllerBE() != null -> {
				ItemVaultBlockEntity main = vault.getControllerBE();
				boolean alongX = main.getMainConnectionAxis() == Direction.Axis.X;
				if (isCut(swap, main.getBlockPos(), alongX ? main.getHeight() : main.getWidth(), main.getWidth(), alongX ? main.getWidth() : main.getHeight(), step)) {
					ConnectivityHandler.splitMulti(main);
				}
			}
			case TrackBlockEntity track when track.getConnections().keySet().stream().anyMatch(end -> !goes(swap, end, step)) -> dropCurves(track);
			case null, default -> {
			}
		}
	}

	/** As items, like when the track is broken. */
	private static void dropCurves(TrackBlockEntity track) {
		track.removeInboundConnections(true);
		track.getConnections().clear();
	}

	@Override
	public void beforeTake(ServerLevel level, BlockPos pos) {
		BlockEntity entity = level.getBlockEntity(pos);
		setDown(entity);
		switch (entity) {
			case FluidTankBlockEntity tank when tank.getControllerBE() != null -> ConnectivityHandler.splitMulti(tank.getControllerBE());
			case ItemVaultBlockEntity vault when vault.getControllerBE() != null -> ConnectivityHandler.splitMulti(vault.getControllerBE());
			case TrackBlockEntity track -> dropCurves(track);
			case null, default -> {
			}
		}
	}

	private boolean isCut(BoxSwap swap, BlockPos corner, int x, int y, int z, Vec3i step) {
		if (uncut.contains(corner)) {
			return false;
		}
		for (BlockPos pos : BlockPos.betweenClosed(corner, corner.offset(x - 1, y - 1, z - 1))) {
			if (!goes(swap, pos, step)) {
				return true;
			}
		}
		uncut.add(corner);
		return false;
	}

	@Override
	public @Nullable Boolean goesAlong(Entity entity) {
		if (!(entity instanceof AbstractContraptionEntity) && entity.getPassengers().stream().noneMatch(AbstractContraptionEntity.class::isInstance)) {
			return null;
		}
		return entity.getSelfAndPassengers().anyMatch(whole::contains);
	}

	@Override
	public void beforeLift(BlockEntity entity, CompoundTag data) {
		if (entity instanceof KineticBlockEntity kinetic) {
			if (kinetic.hasNetwork()) {
				kinetic.getOrCreateNetwork().remove(kinetic);
			}
			kinetic.detachKinetics();
			forgetKinetics(data);
		}
		if (entity instanceof SmartBlockEntity smart) {
			smart.onChunkUnloaded(); // or it thinks that it is being broken, and drops or sets down what it holds
		}
	}

	/** It asks its new neighbours how fast to turn, and in which direction. */
	private static void forgetKinetics(CompoundTag data) {
		data.remove("Speed");
		data.remove("Source");
		data.remove("Network");
		data.remove("Sequence");
	}

	@Override
	public void beforeMove(Entity entity, Vec3i step) {
		entity.getSelfAndPassengers().forEach(part -> {
			if (part instanceof ControlledContraptionEntity controlled) {
				ControlledContraptionEntityAccessor access = (ControlledContraptionEntityAccessor) controlled;
				if (access.getControllerPos() != null) {
					access.setControllerPos(access.getControllerPos().offset(step));
				}
				if (!controlled.level().isClientSide()) { // it does not let itself be teleported
					controlled.setPos(controlled.position().add(step.getX(), step.getY(), step.getZ()));
					controlled.getPassengers().forEach(controlled::positionRider);
				}
			}
			if (part instanceof AbstractContraptionEntity contraption && contraption.getContraption() != null && contraption.getContraption().anchor != null) {
				contraption.getContraption().anchor = contraption.getContraption().anchor.offset(step);
			}
		});
	}

	@Override
	public void afterSwap(BoxSwap swap) {
		ServerLevel level = swap.level();
		// The railway network is kept apart from the blocks, so it has to hear about each track.
		tracks.forEach((from, state) -> TrackPropagator.onRailRemoved(level, from, state));
		tracks.keySet().forEach(from -> TrackPropagator.onRailAdded(level, swap.moved(from), level.getBlockState(swap.moved(from))));
		trains.forEach((train, rail) -> {
			if (!TrainRelocator.relocate(train, level, rail.to, null, false, rail.ahead, null)) {
				for (Carriage carriage : train.carriages) {
					take(swap, new Placed(carriage.anyAvailableEntity(), UnaryOperator.identity()));
				}
				takeWheels(swap, train, true);
			}
		});
		finish();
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

	/** Takes the blocks out that the swap moves. Wheels stay until nothing else is left of the train. */
	private static void take(BoxSwap swap, Placed from) {
		Contraption contraption = from.entity.getContraption();
		Map<BlockPos, StructureBlockInfo> taken = new LinkedHashMap<>();
		for (StructureBlockInfo info : contraption.getBlocks().values()) {
			if (!isPlaceholder(info.state()) && !isBogey(info.state()) && !swap.step(from.middle(info.pos())).equals(Vec3i.ZERO)) {
				together(contraption, info).forEach(part -> taken.put(part.pos(), part));
			}
		}
		if (!taken.isEmpty()) {
			swap.put(takeBlocks(from, taken.values()), from::toWorld);
		}
	}

	private static List<BoxSwap.Loose> takeBlocks(Placed from, Collection<StructureBlockInfo> blocks) {
		AbstractContraptionEntity entity = from.entity;
		ServerLevel level = (ServerLevel) entity.level();
		Contraption contraption = entity.getContraption();
		MountedStorageManager storage = contraption.getStorage();
		// A tank keeps all its fluid in one of its blocks. Split up, each gets its share.
		Map<BlockPos, FluidShare> fluids = new HashMap<>();
		for (StructureBlockInfo info : blocks) {
			if (storage.getFluids().storages.get(info.pos()) instanceof FluidTankMountedStorage tank && !tank.getFluid().isEmpty()) {
				Collection<StructureBlockInfo> parts = together(contraption, info);
				FluidShare share = new FluidShare(tank.getFluid(), parts.size());
				parts.forEach(part -> fluids.put(part.pos(), share));
			}
		}

		List<BoxSwap.Loose> pieces = new ArrayList<>();
		for (StructureBlockInfo info : blocks) {
			stopActor(contraption, info.pos());
			CompoundTag data = info.nbt() == null ? null : info.nbt().copy();
			if (data != null) {
				joinLater(info.state(), data);
				BlockPos pos = BlockPos.containing(from.middle(info.pos()));
				BlockEntity holder = BlockEntity.loadStatic(pos, info.state(), data, level.registryAccess());
				if (holder != null) {
					// While moving, contents are kept apart from the block. This puts them back in.
					holder.setLevel(level);
					storage.unmount(level, info, pos, holder);
					if (holder instanceof FluidTankBlockEntity tank && fluids.containsKey(info.pos())) {
						tank.getTankInventory().setFluid(fluids.get(info.pos()).next());
					}
					data = holder.saveWithFullMetadata(level.registryAccess());
					forgetKinetics(data);
				}
			}
			dismount(entity, info.pos());
			forget(contraption, info.pos());
			TOUCHED.computeIfAbsent(entity, e -> new HashSet<>()).add(info.pos());
			pieces.add(new BoxSwap.Loose(info.pos(), info.state(), data));
		}
		return pieces;
	}

	private static final class FluidShare {
		private final FluidStack fluid;
		private int amount;
		private int parts;

		FluidShare(FluidStack fluid, int parts) {
			this.fluid = fluid;
			this.amount = fluid.getAmount();
			this.parts = parts;
		}

		FluidStack next() {
			int share = Math.ceilDiv(amount, parts--);
			amount -= share;
			return share == 0 ? FluidStack.EMPTY : fluid.copyWithAmount(share);
		}
	}

	/** The tank or vault this was part of is no more: it is one of its own, until it looks for others around it. */
	private static void joinLater(BlockState state, CompoundTag data) {
		if (!(state.getBlock() instanceof FluidTankBlock) && !(state.getBlock() instanceof ItemVaultBlock)) {
			return;
		}
		data.remove("Controller");
		data.remove("LastKnownPos");
		data.putInt("Size", 1);
		data.putInt("Height", 1); // of a tank
		data.putInt("Length", 1); // of a vault
		data.putBoolean("Uninitialized", true);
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

	/** If all of a train moves with the track under it: where its last wheel goes. */
	private static @Nullable Rail rail(BoxSwap swap, Train train) {
		Vec3i common = null;
		for (Carriage carriage : train.carriages) {
			CarriageContraptionEntity entity = carriage.anyAvailableEntity();
			Vec3i step = entity == null || !isReachable(entity) || entity.getContraption() == null ? null : step(swap, new Placed(entity, UnaryOperator.identity()));
			if (step == null || common != null && !common.equals(step)) {
				return null;
			}
			common = step;
		}
		if (common == null || train.graph == null || train.derailed) {
			return null;
		}
		Vec3 last = train.carriages.getLast().getTrailingPoint().getPosition(train.graph);
		Vec3 first = train.carriages.getFirst().getLeadingPoint().getPosition(train.graph);
		BlockPos under = BlockPos.containing(last);
		for (BlockPos pos : new BlockPos[]{under, under.below()}) {
			if (swap.level().getBlockState(pos).getBlock() instanceof ITrackBlock && goes(swap, pos, common)) {
				return new Rail(pos.offset(common), first.subtract(last).normalize());
			}
		}
		return null;
	}

	/** Takes the wheels of all carriages, which is the end of the train. Only if they are all inside, unless forced. */
	private static void takeWheels(BoxSwap swap, Train train, boolean force) {
		List<Placed> carriages = train.carriages.stream().map(carriage -> new Placed(carriage.anyAvailableEntity(), UnaryOperator.identity())).toList();
		if (!force && carriages.stream().anyMatch(carriage -> step(swap, carriage) == null)) {
			return;
		}
		ServerLevel level = swap.level();
		for (Placed carriage : carriages) {
			swap.put(takeBlocks(carriage, List.copyOf(carriage.entity.getContraption().getBlocks().values())), carriage::toWorld);
			TOUCHED.remove(carriage.entity);
			carriage.entity.discard();
		}
		GlobalStation station = train.getCurrentStation();
		if (station != null) {
			station.cancelReservation(train);
		}
		Create.RAILWAYS.removeTrain(train.id);
		level.getServer().getPlayerList().broadcastAll(new RemoveTrainPacket(train));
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

	private static void finish() {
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

	/** Blaze burners. One burning on a blaze cake keeps its hotter flame. */
	static boolean burnFor(BlockEntity entity, int ticks) {
		if (!(entity instanceof BlazeBurnerBlockEntity burner)) {
			return false;
		}
		if (!burner.isCreative() && burner.getActiveFuel() != BlazeBurnerBlockEntity.FuelType.SPECIAL && burner.getRemainingBurnTime() < ticks) {
			BlazeBurnerBlockEntityAccessor access = (BlazeBurnerBlockEntityAccessor) burner;
			access.setActiveFuel(BlazeBurnerBlockEntity.FuelType.NORMAL);
			access.setRemainingBurnTime(ticks);
			burner.updateBlockState();
			burner.setChanged();
		}
		return true;
	}
}

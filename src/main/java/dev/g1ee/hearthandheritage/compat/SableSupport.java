package dev.g1ee.hearthandheritage.compat;

import dev.g1ee.hearthandheritage.timefreeze.BoxSwap;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import dev.g1ee.hearthandheritage.timefreeze.FreezeSupport;
import dev.g1ee.hearthandheritage.timefreeze.FrozenBoxes;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.plot.SubLevelContainerHolder;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Sable's physics structures ("sub-levels"). Their blocks are ordinary blocks of the same level, in a plot far
 * away, and a pose says where the plot is seen. What a swap cuts out of a structure becomes a structure of its
 * own. Sable itself updates the mass of the rest, splits what comes apart and removes what is empty.
 */
public final class SableSupport implements FreezeSupport {
	/** Where a structure's center of mass (in its plot, and in the world) was when time stopped for it, and how it was moving. */
	private record Held(Vector3d center, Vector3d position, Quaterniond orientation, Vector3d linear, Vector3d angular) {
		/** Its center of mass is somewhere else once it gains or loses blocks. The blocks that stay must not move for that. */
		void follow(Pose3dc pose) {
			Vector3d by = new Vector3d(pose.rotationPoint()).sub(center);
			center.set(pose.rotationPoint());
			position.add(orientation.transform(by));
		}
	}

	private static final Map<ServerSubLevel, Held> HELD = new IdentityHashMap<>();
	/** What the swap going on moves in one piece. */
	private static final Map<SubLevel, Vec3i> WHOLE = new IdentityHashMap<>();

	// --- standing still ---------------------------------------------------------------------------

	public static boolean isFrozen(SubLevel structure) {
		return isFrozen(structure, TimeFreeze.boxes(structure.getLevel()));
	}

	private static boolean isFrozen(SubLevel structure, FrozenBoxes boxes) {
		if (boxes.isEmpty() || structure.isRemoved()) {
			return false;
		}
		AABB bounds = aabb(structure.boundingBox());
		for (FreezeBox box : boxes.all().values()) {
			if (box.intersects(bounds)) {
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean isFrozen(Level level, BlockPos pos, FrozenBoxes boxes) {
		return SableCompanion.INSTANCE.getContaining(level, pos) instanceof SubLevel structure && isFrozen(structure, boxes);
	}

	@Override
	public void forEachChunk(ServerLevel level, FrozenBoxes boxes, Consumer<ChunkPos> chunks) {
		for (SubLevel structure : all(level)) {
			if (isFrozen(structure, boxes)) {
				BoundingBox3ic plot = structure.getPlot().getBoundingBox();
				for (int x = SectionPos.blockToSectionCoord(plot.minX()); x <= SectionPos.blockToSectionCoord(plot.maxX()); x++) {
					for (int z = SectionPos.blockToSectionCoord(plot.minZ()); z <= SectionPos.blockToSectionCoord(plot.maxZ()); z++) {
						chunks.accept(new ChunkPos(x, z));
					}
				}
			}
		}
	}

	/** Copied, because structures can split up or go away while something is done to them. */
	public static List<SubLevel> all(Level level) {
		return level instanceof SubLevelContainerHolder holder && holder.sable$getPlotContainer() != null ? List.copyOf(holder.sable$getPlotContainer().getAllSubLevels()) : List.of();
	}

	/** Runs a step of the physics without letting it move frozen structures. Others can still bump into them. */
	public static void physicsStep(ServerLevel level, PhysicsPipeline physics, Runnable step) {
		FrozenBoxes boxes = TimeFreeze.boxes(level);
		if (boxes.isEmpty() && HELD.isEmpty()) {
			step.run();
			return;
		}
		HELD.keySet().removeIf(SubLevel::isRemoved);
		List<ServerSubLevel> still = new ArrayList<>();
		for (SubLevel one : all(level)) {
			ServerSubLevel structure = (ServerSubLevel) one;
			if (isFrozen(structure, boxes)) {
				HELD.computeIfAbsent(structure, key -> new Held(new Vector3d(key.logicalPose().rotationPoint()), new Vector3d(key.logicalPose().position()), new Quaterniond(key.logicalPose().orientation()),
						physics.getLinearVelocity(key, new Vector3d()), physics.getAngularVelocity(key, new Vector3d())));
				physics.resetVelocity(structure);
				still.add(structure);
			} else {
				Held held = HELD.remove(structure);
				if (held != null) {
					physics.addLinearAndAngularVelocity(structure, held.linear, held.angular);
					physics.wakeUp(structure);
				}
			}
		}
		step.run();
		for (ServerSubLevel structure : still) {
			if (!structure.isRemoved()) {
				Held held = HELD.get(structure);
				held.follow(structure.logicalPose());
				physics.teleport(structure, held.position, held.orientation);
				physics.resetVelocity(structure);
			}
		}
	}

	// --- swapping ---------------------------------------------------------------------------------

	private static List<SubLevel> near(ServerLevel level, AABB area) {
		return all(level).stream().filter(structure -> !structure.isRemoved() && aabb(structure.boundingBox()).intersects(area)).toList();
	}

	@Override
	public void prepare(BoxSwap swap) {
		WHOLE.clear();
		ServerLevel level = swap.level();
		for (SubLevel structure : near(level, swap.area())) {
			Pose3d pose = new Pose3d(structure.logicalPose());
			Map<BlockPos, Vec3i> steps = new LinkedHashMap<>();
			List<BlockPos> rest = new ArrayList<>();
			Vec3i common = null;
			boolean together = true;
			BoundingBox3ic plot = structure.getPlot().getBoundingBox();
			for (BlockPos pos : BlockPos.betweenClosed(plot.minX(), plot.minY(), plot.minZ(), plot.maxX(), plot.maxY(), plot.maxZ())) {
				if (level.getBlockState(pos).isAir()) {
					continue;
				}
				Vec3i step = swap.step(pose.transformPosition(Vec3.atCenterOf(pos)));
				together &= common == null || common.equals(step);
				common = step;
				if (step.equals(Vec3i.ZERO)) {
					rest.add(pos.immutable());
				} else {
					steps.put(pos.immutable(), step);
				}
			}
			if (steps.isEmpty()) {
				continue;
			}
			if (together) {
				WHOLE.put(structure, common);
				continue;
			}
			// Ask for all of them first: a tank that is split up shares its water between all its blocks.
			steps.keySet().forEach(pos -> TimeFreeze.SUPPORT.forEach(support -> support.beforeTake(level, pos)));
			Map<Vec3i, List<BlockPos>> parts = new LinkedHashMap<>();
			steps.forEach((pos, step) -> parts.computeIfAbsent(step, key -> new ArrayList<>()).add(pos));
			parts.forEach((step, blocks) -> {
				if (hasMass(level, blocks)) {
					WHOLE.put(cutOut((ServerSubLevel) structure, blocks), step);
				} else {
					swap.put(blocks.stream().map(swap::take).toList(), pose::transformPosition);
				}
			});
			if (!hasMass(level, rest)) {
				swap.put(rest.stream().map(swap::take).toList(), pose::transformPosition);
			}
		}
	}

	/** Sable deletes structures without it, such as a lone torch. That is put down as a block instead. */
	private static boolean hasMass(ServerLevel level, List<BlockPos> blocks) {
		return blocks.stream().mapToDouble(pos -> PhysicsBlockPropertyHelper.getMass(level, pos, level.getBlockState(pos))).sum() > 0;
	}

	/** Makes some of a structure's blocks a structure of their own, which stays where it is and moves on like the rest. */
	private static ServerSubLevel cutOut(ServerSubLevel structure, List<BlockPos> blocks) {
		ServerSubLevel part = SubLevelAssemblyHelper.assembleBlocks((ServerLevel) structure.getLevel(), blocks.getFirst(), blocks, BoundingBox3i.from(blocks).expand(1, 1, 1));
		// Or it would be seen gliding over from the rest of the structure.
		part.clearSplitFrom();
		Held held = HELD.get(structure);
		if (held != null) {
			Vector3d position = new Vector3d(part.logicalPose().position());
			Vector3d around = new Vector3d(held.angular).cross(new Vector3d(position).sub(held.position));
			HELD.put(part, new Held(new Vector3d(part.logicalPose().rotationPoint()), position, new Quaterniond(part.logicalPose().orientation()),
					around.add(held.linear), new Vector3d(held.angular)));
		}
		return part;
	}

	/** What is on a structure lives in its plot, and never goes by itself. */
	@Override
	public @Nullable Boolean goesAlong(Entity entity) {
		return SableCompanion.INSTANCE.getContaining(entity.level(), entity.blockPosition()) != null ? false : null;
	}

	@Override
	public void afterSwap(BoxSwap swap) {
		SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(swap.level());
		WHOLE.forEach((one, step) -> {
			if (system == null || one.isRemoved() || !(one instanceof ServerSubLevel structure)) {
				return;
			}
			Vector3d to = new Vector3d(structure.logicalPose().position()).add(step.getX(), step.getY(), step.getZ());
			system.getPipeline().teleport(structure, to, structure.logicalPose().orientation());
			structure.logicalPose().position().set(to);
			structure.updateLastPose();
			structure.updateBoundingBox();
			Held held = HELD.get(structure);
			if (held != null) {
				held.position.set(to);
			}
			swap.jumped(structure.getUniqueId(), step);
		});
		WHOLE.clear();
	}

	static void addSpaces(ServerLevel level, AABB area, List<Compat.Space> spaces) {
		for (SubLevel structure : near(level, area)) {
			if (!WHOLE.containsKey(structure)) {
				Pose3dc pose = structure.logicalPose();
				spaces.add(new Compat.Space(transformed(area, pose::transformPositionInverse), pose::transformPosition));
			}
		}
	}

	private static AABB aabb(BoundingBox3dc bounds) {
		return new AABB(bounds.minX(), bounds.minY(), bounds.minZ(), bounds.maxX(), bounds.maxY(), bounds.maxZ());
	}

	/** The box around a box's transformed corners. */
	private static AABB transformed(AABB box, UnaryOperator<Vec3> transform) {
		AABB result = null;
		for (int corner = 0; corner < 8; corner++) {
			Vec3 at = transform.apply(new Vec3((corner & 1) == 0 ? box.minX : box.maxX, (corner & 2) == 0 ? box.minY : box.maxY,
					(corner & 4) == 0 ? box.minZ : box.maxZ));
			result = result == null ? new AABB(at, at) : result.minmax(new AABB(at, at));
		}
		return result;
	}
}

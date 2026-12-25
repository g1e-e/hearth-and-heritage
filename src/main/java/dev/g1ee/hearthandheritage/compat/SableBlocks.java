package dev.g1ee.hearthandheritage.compat;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Sable's physics structures ("sub-levels"). Their blocks are ordinary blocks of the same level, in a plot far
 * away, and a pose says where the plot is seen. Setting a block there is all it takes: Sable itself updates
 * the mass, splits what comes apart and removes what is empty.
 */
final class SableBlocks {
	private record Block(Vec3 at, BlockState state, BlockPos stored) implements MovingBlocks.Found {
	}

	private SableBlocks() {
	}

	/** The structures whose bounds touch the area. A copy, because taking blocks can remove or split them. */
	private static List<SubLevelAccess> near(ServerLevel level, AABB area) {
		List<SubLevelAccess> near = new ArrayList<>();
		SableCompanion.INSTANCE.getAllIntersecting(level, new BoundingBox3d(area)).forEach(near::add);
		return near;
	}

	static void find(ServerLevel level, Vec3 center, double radius, Consumer<MovingBlocks.Found> found) {
		for (SubLevelAccess structure : near(level, AABB.ofSize(center, 2 * radius, 2 * radius, 2 * radius))) {
			Pose3dc pose = structure.logicalPose();
			BoundingBox3dc bounds = structure.boundingBox();
			AABB seen = new AABB(bounds.minX(), bounds.minY(), bounds.minZ(), bounds.maxX(), bounds.maxY(), bounds.maxZ())
					.intersect(AABB.ofSize(center, 2 * radius + 2, 2 * radius + 2, 2 * radius + 2));
			AABB inside = transformed(seen, pose::transformPositionInverse);
			for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(inside.minX), Math.max(level.getMinY(), Mth.floor(inside.minY)), Mth.floor(inside.minZ),
					Mth.floor(inside.maxX), Math.min(level.getMaxY(), Mth.floor(inside.maxY)), Mth.floor(inside.maxZ))) {
				Vec3 at = pose.transformPosition(Vec3.atCenterOf(pos));
				if (at.distanceToSqr(center) > radius * radius || SableCompanion.INSTANCE.getContaining(level, pos) != structure) {
					continue;
				}
				BlockState state = level.getBlockState(pos);
				if (!state.isAir()) {
					found.accept(new Block(at, state, pos.immutable()));
				}
			}
		}
	}

	static Vec3 toWorld(ServerLevel level, Vec3 stored) {
		return SableCompanion.INSTANCE.projectOutOfSubLevel(level, stored);
	}

	static void addSpaces(ServerLevel level, AABB area, List<MovingBlocks.Space> spaces) {
		for (SubLevelAccess structure : near(level, area)) {
			Pose3dc pose = structure.logicalPose();
			spaces.add(new MovingBlocks.Space(transformed(area, pose::transformPositionInverse), pose::transformPosition, pose::transformPositionInverse));
		}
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

package dev.g1ee.hearthandheritage.client.compat;

import dev.g1ee.hearthandheritage.compat.SableSupport;
import dev.g1ee.hearthandheritage.timefreeze.FreezeSupport;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.network.client.SubLevelSnapshotInterpolator;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.Level;

import java.util.UUID;

/** What the client does with Sable's structures on top of {@link SableSupport}. Only used with Sable. */
public final class SableClientSupport implements FreezeSupport {
	/** Moves a structure at once. Sable would let it glide there. */
	@Override
	public void jumped(Level level, UUID id, Vec3i step) {
		for (SubLevel one : SableSupport.all(level)) {
			if (id.equals(one.getUniqueId()) && one instanceof ClientSubLevel structure) {
				Pose3d pose = structure.logicalPose();
				pose.position().add(step.getX(), step.getY(), step.getZ());
				SubLevelSnapshotInterpolator interpolator = structure.getInterpolator();
				synchronized (interpolator.buffer) {
					interpolator.buffer.clear();
					interpolator.setFirstPoses(pose, pose);
				}
				structure.updateLastPose();
				structure.forceUpdateBounds();
			}
		}
	}
}

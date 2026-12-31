package dev.g1ee.hearthandheritage.compat;

import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Other mods that keep blocks moving instead of leaving them in the world's grid: Create's contraptions and
 * trains, and Sable's physics structures. Both mods are optional. This class must not mention any of their
 * classes; only {@link CreateSupport} and {@link SableSupport} do, and those load only with their mod.
 */
public final class Compat {
	/** Create Fly. Other ports of Create share the id, but not its classes. */
	public static final boolean CREATE = FabricLoader.getInstance().getModContainer("create")
			.flatMap(mod -> mod.findPath("com/zurrtum/create/Create.class")).isPresent();
	public static final boolean SABLE = FabricLoader.getInstance().isModLoaded("sable");
	/** These two only change how the world is drawn. */
	public static final boolean SODIUM = FabricLoader.getInstance().isModLoaded("sodium");
	public static final boolean IRIS = FabricLoader.getInstance().isModLoaded("iris");

	private Compat() {
	}

	public static void init() {
		// First, so that it is known which structures move as a whole, with the contraptions on them.
		if (SABLE) {
			TimeFreeze.SUPPORT.add(new SableSupport());
		}
		if (CREATE) {
			TimeFreeze.SUPPORT.add(new CreateSupport());
		}
	}

	/** On the client: these blocks were taken out of the contraption with this entity id. */
	public static void taken(@Nullable Entity contraption, List<BlockPos> blocks) {
		if (CREATE && contraption != null) {
			CreateSupport.forgetOnClient(contraption, blocks);
		}
	}

	/** Lights a block of another mod that burns fuel, for at least this many ticks. Returns whether it is one. */
	public static boolean burnFor(BlockEntity entity, int ticks) {
		return CREATE && CreateSupport.burnFor(entity, ticks);
	}

	/** A place to look for entities: the world itself, or the inside of a Sable structure. */
	record Space(AABB area, UnaryOperator<Vec3> toWorld) {
	}

	/** Structures that a swap moves as a whole are left out, together with all that is on them. */
	static List<Space> spaces(ServerLevel level, AABB area) {
		List<Space> spaces = new ArrayList<>();
		spaces.add(new Space(area, at -> at));
		if (SABLE) {
			SableSupport.addSpaces(level, area, spaces);
		}
		return spaces;
	}
}

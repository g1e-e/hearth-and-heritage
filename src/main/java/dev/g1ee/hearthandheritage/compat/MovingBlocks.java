package dev.g1ee.hearthandheritage.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Blocks that other mods keep moving instead of leaving in the world's grid: Create's contraptions and
 * trains, and Sable's physics structures. Both mods are optional. This class must not mention any of their
 * classes; only {@link CreateBlocks} and {@link SableBlocks} do, and those load only with their mod.
 */
public final class MovingBlocks {
	/** Create Fly. Other ports of Create share the id, but not its classes. */
	public static final boolean CREATE = FabricLoader.getInstance().getModContainer("create")
			.flatMap(mod -> mod.findPath("com/zurrtum/create/Create.class")).isPresent();
	public static final boolean SABLE = FabricLoader.getInstance().isModLoaded("sable");

	/**
	 * A block that was taken out of a moving structure.
	 *
	 * @param from where it was in the world
	 */
	public record Piece(BlockState state, @Nullable CompoundTag data, Vec3 from) {
	}

	/** A block of a moving structure, still in it. */
	public interface Found {
		/** The middle of the block, in the world. */
		Vec3 at();

		BlockState state();

		/**
		 * Where the level itself has this block, or null when only the structure does. Sable stores its
		 * structures as ordinary blocks far away, so those can be taken like any other block.
		 */
		default @Nullable BlockPos stored() {
			return null;
		}

		/** Takes it out of the structure, with all that only works together with it. Empty when it is gone already. */
		default List<Piece> take() {
			throw new UnsupportedOperationException();
		}
	}

	private MovingBlocks() {
	}

	/** Finds the blocks of all moving structures within the radius. Call {@link #finish} after taking some. */
	public static void find(ServerLevel level, Vec3 center, double radius, Consumer<Found> found) {
		if (SABLE) {
			SableBlocks.find(level, center, radius, found);
		}
		if (CREATE) {
			CreateBlocks.find(level, center, radius, found);
		}
	}

	/** Lets the structures that lost blocks catch up, and removes those with nothing left. */
	public static void finish() {
		if (CREATE) {
			CreateBlocks.finish();
		}
	}

	/** On the client: these blocks were taken out of the contraption with this entity id. */
	public static void taken(@Nullable Entity contraption, List<BlockPos> blocks) {
		if (CREATE && contraption != null) {
			CreateBlocks.forgetOnClient(contraption, blocks);
		}
	}

	/**
	 * The first block of a contraption or train between two points in the world, or null. Sable's structures
	 * are left out because the level's own clip already hits them.
	 */
	public static @Nullable Found clip(ServerLevel level, Vec3 from, Vec3 to) {
		return CREATE ? CreateBlocks.clip(level, from, to) : null;
	}

	/** Gets a block ready to be taken out of the level. This can change what is there. */
	public static void beforeRemoval(ServerLevel level, BlockPos pos) {
		if (CREATE) {
			CreateBlocks.beforeRemoval(level, pos);
		}
	}

	public static void afterRemoval(ServerLevel level, BlockPos pos, BlockState state) {
		if (CREATE) {
			CreateBlocks.afterRemoval(level, pos, state);
		}
	}

	/**
	 * For a block that forms a bigger one with its neighbours, like Create's tanks: makes its data that of a
	 * single one, which joins the others in its next tick. Returns whether this is such a block.
	 */
	public static boolean joinLater(BlockState state, CompoundTag data) {
		return CREATE && CreateBlocks.joinLater(state, data);
	}

	/** Where something in the level is seen: elsewhere if it is part of a Sable structure. */
	public static Vec3 toWorld(ServerLevel level, Vec3 stored) {
		return SABLE ? SableBlocks.toWorld(level, stored) : stored;
	}

	public static BlockPos toWorld(ServerLevel level, BlockPos stored) {
		return SABLE ? BlockPos.containing(SableBlocks.toWorld(level, Vec3.atCenterOf(stored))) : stored;
	}

	/** A place to look for entities: the world itself, or the inside of a Sable structure. */
	record Space(AABB area, UnaryOperator<Vec3> toWorld, UnaryOperator<Vec3> fromWorld) {
	}

	static List<Space> spaces(ServerLevel level, AABB area) {
		List<Space> spaces = new ArrayList<>();
		spaces.add(new Space(area, at -> at, at -> at));
		if (SABLE) {
			SableBlocks.addSpaces(level, area, spaces);
		}
		return spaces;
	}
}

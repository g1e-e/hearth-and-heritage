package dev.g1ee.hearthandheritage.client.timefreeze;

import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * How frozen things looked at the moment time stopped. Animations often run on the clock instead of on
 * ticks, so not ticking is not enough: what was worked out for that one frame is drawn over and over.
 */
public final class FrozenVisuals {
	private static final Map<Entity, EntityRenderState> ENTITIES = new IdentityHashMap<>();
	private static final Map<BlockEntity, BlockEntityRenderState> BLOCK_ENTITIES = new IdentityHashMap<>();
	private static boolean keeping;

	private FrozenVisuals() {
	}

	/** Whether what is being worked out now will be drawn again in later frames. */
	public static boolean isKeeping() {
		return keeping;
	}

	private static <S> S keep(Supplier<S> extract) {
		boolean before = keeping;
		keeping = true;
		try {
			return extract.get();
		} finally {
			keeping = before;
		}
	}

	public static EntityRenderState entity(Entity entity, Supplier<EntityRenderState> extract) {
		if (!TimeFreeze.isFrozen(entity)) {
			ENTITIES.remove(entity);
			return extract.get();
		}
		EntityRenderState state = ENTITIES.get(entity);
		if (state == null) {
			state = keep(extract);
			ENTITIES.put(entity, state);
		}
		return state;
	}

	@SuppressWarnings("unchecked")
	public static <S extends BlockEntityRenderState> @Nullable S blockEntity(BlockEntity entity, Supplier<@Nullable S> extract) {
		if (entity.getLevel() == null || !TimeFreeze.isFrozen(entity.getLevel(), entity.getBlockPos())) {
			BLOCK_ENTITIES.remove(entity);
			return extract.get();
		}
		S state = (S) BLOCK_ENTITIES.get(entity);
		if (state == null) {
			state = keep(extract);
			if (state != null) {
				BLOCK_ENTITIES.put(entity, state);
			}
		}
		return state;
	}

	/** Forgets what is not frozen any more. */
	static void purge(ClientLevel level) {
		ENTITIES.keySet().removeIf(entity -> entity.isRemoved() || entity.level() != level || !TimeFreeze.isFrozen(entity));
		BLOCK_ENTITIES.keySet().removeIf(entity -> entity.isRemoved() || entity.getLevel() != level || !TimeFreeze.isFrozen(level, entity.getBlockPos()));
	}

	static void clear() {
		if (!ENTITIES.isEmpty() || !BLOCK_ENTITIES.isEmpty()) {
			ENTITIES.clear();
			BLOCK_ENTITIES.clear();
		}
	}
}

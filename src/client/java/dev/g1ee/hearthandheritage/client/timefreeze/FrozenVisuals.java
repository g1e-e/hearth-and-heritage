package dev.g1ee.hearthandheritage.client.timefreeze;

import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.Vec3i;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * How frozen things looked at the moment time stopped. Animations often run on the clock instead of on
 * ticks, so not ticking is not enough: what was worked out for that one frame is drawn over and over.
 */
public final class FrozenVisuals {
	private static final Map<Entity, EntityRenderState> ENTITIES = new IdentityHashMap<>();
	/** How far into a tick each of them stopped. */
	private static final Map<Entity, Float> STOPPED = new IdentityHashMap<>();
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

	/** @param extract works out how it looks, that far into the tick */
	public static EntityRenderState entity(Entity entity, float partialTick, Function<Float, EntityRenderState> extract) {
		if (!TimeFreeze.isFrozen(entity)) {
			ENTITIES.remove(entity);
			STOPPED.remove(entity);
			return extract.apply(partialTick);
		}
		EntityRenderState state = ENTITIES.get(entity);
		if (state == null) {
			float stopped = STOPPED.computeIfAbsent(entity, key -> partialTick);
			state = keep(() -> extract.apply(stopped));
			ENTITIES.put(entity, state);
		}
		return state;
	}

	/** These have changed while time stands still. They are drawn anew, at the same moment. */
	public static void changed(Predicate<Entity> which) {
		ENTITIES.keySet().removeIf(which);
	}

	/** It has been drawn by something else until now, which stopped it that far into the tick. */
	static void stopped(Entity entity, float partialTick) {
		STOPPED.put(entity, partialTick);
	}

	/** An entity is somewhere else now, but still looks the same. */
	static void move(Entity entity, Vec3i step) {
		EntityRenderState state = ENTITIES.get(entity);
		if (state != null) {
			state.x += step.getX();
			state.y += step.getY();
			state.z += step.getZ();
		}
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
		STOPPED.keySet().removeIf(entity -> entity.isRemoved() || entity.level() != level || !TimeFreeze.isFrozen(entity));
		BLOCK_ENTITIES.keySet().removeIf(entity -> entity.isRemoved() || entity.getLevel() != level || !TimeFreeze.isFrozen(level, entity.getBlockPos()));
	}

	static void clear() {
		if (!ENTITIES.isEmpty() || !BLOCK_ENTITIES.isEmpty()) {
			ENTITIES.clear();
			STOPPED.clear();
			BLOCK_ENTITIES.clear();
		}
	}
}

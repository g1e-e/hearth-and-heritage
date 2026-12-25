package dev.g1ee.hearthandheritage.client.timefreeze;

import com.zurrtum.create.client.flywheel.api.instance.Instance;
import com.zurrtum.create.client.flywheel.api.visual.DynamicVisual;
import com.zurrtum.create.client.flywheel.api.visual.Visual;
import com.zurrtum.create.client.flywheel.api.visualization.VisualizationManager;
import com.zurrtum.create.client.flywheel.impl.visual.DynamicVisualContextImpl;
import com.zurrtum.create.client.flywheel.impl.visual.NonLimiter;
import com.zurrtum.create.client.flywheel.impl.visualization.VisualManagerImpl;
import com.zurrtum.create.client.flywheel.impl.visualization.storage.Storage;
import com.zurrtum.create.client.flywheel.lib.visualization.VisualizationHelper;
import com.zurrtum.create.content.contraptions.AbstractContraptionEntity;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import dev.g1ee.hearthandheritage.client.flight.ClientFlight;
import dev.g1ee.hearthandheritage.client.mixin.create.StorageAccessor;
import dev.g1ee.hearthandheritage.timefreeze.TimeFreeze;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.FrustumIntersection;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Holds what Flywheel draws for frozen blocks and entities. Its visuals do not get their ticks and frames
 * any more, and the parts that turn or scroll by the graphics card's own clock are stopped where they are.
 * Only used with Create, which brings Flywheel along.
 */
public final class FrozenFlywheel {
	/** A visual that says itself where it is drawn. Everything else is moved by {@link FlywheelTextures}. */
	public interface Moving {
		void hearthAndHeritage$place(DynamicVisual.Context context);
	}

	/** The clock's part of an instance: it is drawn at offset + speed * time. */
	private record Clock(Field speed, Field offset, float perTick, float wrap) {
	}

	private record Stopped(Instance instance, Clock clock, float speed, float offset, float stoppedOffset) {
	}

	private static final class Held {
		final Object owner;
		final List<Stopped> stopped = new ArrayList<>();

		Held(Object owner) {
			this.owner = owner;
		}
	}

	private static final Map<Visual, Held> HELD = new IdentityHashMap<>();
	/** When each thing stopped. Flywheel makes new visuals for it when the camera has gone far enough. */
	private static final Map<Object, Float> SINCE = new IdentityHashMap<>();
	/** What was on its way after a swap in the last frame. */
	private static Set<Object> flying = Set.of();
	private static final Set<Object> UPDATE_LATER = Collections.newSetFromMap(new ConcurrentHashMap<>());
	private static final Map<Class<?>, List<Clock>> CLOCKS = new ConcurrentHashMap<>();
	private static final Map<Class<?>, List<Field>> FIELDS = new ConcurrentHashMap<>();
	/** Read by Flywheel's worker threads, so it is replaced and never changed. */
	private static volatile Set<Object> frozen = Set.of();

	/**
	 * What the game itself draws until it has landed. Flywheel puts chests, minecarts and the like together from parts
	 * that do not tell which block they belong to, so they would not stay together. Replaced and never changed.
	 */
	private static volatile Set<Object> handedOver = Set.of();

	private FrozenFlywheel() {
	}

	public static boolean isFrozen(Object visual) {
		Set<Object> now = frozen;
		return !now.isEmpty() && now.contains(visual);
	}

	/** Whether Flywheel draws something, so that the game must not. */
	public static boolean draws(BlockEntity entity) {
		return !isHandedOver(entity) && entity.getLevel() != null && VisualizationManager.supportsVisualization(entity.getLevel()) && VisualizationHelper.skipVanillaRender(entity);
	}

	public static boolean isHandedOver(Object owner) {
		Set<Object> now = handedOver;
		return !now.isEmpty() && now.contains(owner);
	}

	/** Has only the game draw what is its own, and returns the block entities that it did not draw until now. */
	public static List<BlockEntity> handOver(Level level, List<BlockEntity> blockEntities, List<Entity> entities) {
		VisualizationManager manager = VisualizationManager.get(level);
		if (manager == null) {
			return List.of();
		}
		Set<Object> owners = Collections.newSetFromMap(new IdentityHashMap<>());
		List<BlockEntity> found = new ArrayList<>();
		for (BlockEntity entity : blockEntities) {
			if (BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType()).getNamespace().equals(Identifier.DEFAULT_NAMESPACE) && VisualizationHelper.canVisualize(entity)) {
				if (draws(entity)) {
					found.add(entity);
				}
				owners.add(entity);
				manager.blockEntities().queueRemove(entity);
			}
		}
		for (Entity entity : entities) {
			if (BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getNamespace().equals(Identifier.DEFAULT_NAMESPACE) && VisualizationHelper.canVisualize(entity)) {
				owners.add(entity);
				Float since = SINCE.get(entity);
				if (since != null) {
					FrozenVisuals.stopped(entity, Mth.frac(since));
				}
				manager.entities().queueRemove(entity);
			}
		}
		handedOver = owners;
		return found;
	}

	/** Flywheel draws them again. */
	public static void takeBack(@Nullable Level level) {
		Set<Object> owners = handedOver;
		handedOver = Set.of();
		VisualizationManager manager = owners.isEmpty() || level == null ? null : VisualizationManager.get(level);
		if (manager == null) {
			return;
		}
		for (Object owner : owners) {
			if (owner instanceof BlockEntity entity && !entity.isRemoved()) {
				manager.blockEntities().queueAdd(entity);
			} else if (owner instanceof Entity entity && !entity.isRemoved()) {
				manager.entities().queueAdd(entity);
			}
		}
	}

	public static boolean isContraption(Entity entity) {
		return entity instanceof AbstractContraptionEntity;
	}

	/** Remembers that a frozen visual has news to show, or returns false if it is not frozen. */
	public static boolean updateLater(@Nullable Visual visual) {
		if (visual == null || !isFrozen(visual)) {
			return false;
		}
		UPDATE_LATER.add(visual);
		return true;
	}

	/** @param time in ticks, on the clock that the graphics card gets */
	public static void beforeFrame(LevelAccessor level, VisualManagerImpl<BlockEntity, ?> blockEntities, VisualManagerImpl<Entity, ?> entities, float time) {
		if (level != Minecraft.getInstance().level || HELD.isEmpty() && !ClientFreeze.isActive()) {
			return;
		}
		Set<Object> now = Collections.newSetFromMap(new IdentityHashMap<>());
		find(blockEntities.getStorage(), entity -> !entity.isRemoved() && TimeFreeze.isFrozen((Level) level, entity.getBlockPos()), now, time);
		find(entities.getStorage(), entity -> !entity.isRemoved() && TimeFreeze.isFrozen(entity), now, time);
		for (Visual visual : List.copyOf(HELD.keySet())) {
			if (now.contains(visual)) {
				continue;
			}
			Held held = HELD.remove(visual);
			held.stopped.forEach(FrozenFlywheel::resume);
			if (UPDATE_LATER.remove(visual)) {
				if (held.owner instanceof BlockEntity entity) {
					blockEntities.queueUpdate(entity);
				} else if (held.owner instanceof Entity entity) {
					entities.queueUpdate(entity);
				}
			}
		}
		Set<Object> owners = Collections.newSetFromMap(new IdentityHashMap<>());
		HELD.values().forEach(held -> owners.add(held.owner));
		SINCE.keySet().retainAll(owners);
		placeFlying(now);
		frozen = now;
	}

	/** Also once more for what has just arrived. */
	private static void placeFlying(Set<Object> frozen) {
		Set<Object> before = flying;
		flying = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Map.Entry<Visual, Held> entry : HELD.entrySet()) {
			Object visual = entry.getKey();
			if (!(entry.getValue().owner instanceof Entity entity)) {
				continue;
			}
			boolean flies = ClientFlight.isFlying(entity);
			if (flies) {
				flying.add(visual);
			}
			// One that lost blocks to the swap still has to show that.
			boolean changed = visual instanceof Moving && ClientFlight.isUnderWay();
			if (!flies && !changed && !before.contains(visual)) {
				continue;
			}
			if (visual instanceof Moving moving) {
				Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
				float stoppedAt = Mth.frac(SINCE.getOrDefault(entity, 0.0F));
				moving.hearthAndHeritage$place(new DynamicVisualContextImpl(camera, new FrustumIntersection(), stoppedAt, new NonLimiter()));
			} else {
				// It only looks up where it is.
				frozen.remove(visual);
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static <T> void find(Storage<T> storage, Predicate<T> isFrozen, Set<Object> now, float time) {
		((StorageAccessor<T>) storage).getVisuals().forEach((owner, visual) -> {
			if (visual == null || !isFrozen.test(owner)) {
				return;
			}
			now.add(visual);
			if (!HELD.containsKey(visual)) {
				Held held = new Held(owner);
				float since = SINCE.computeIfAbsent(owner, key -> time);
				instances(visual, Collections.newSetFromMap(new IdentityHashMap<>()), instance -> stop(instance, since, held.stopped));
				HELD.put(visual, held);
			}
		});
	}

	// --- the graphics card's clock ----------------------------------------------------------------

	private static List<Clock> clocks(Class<?> type) {
		return CLOCKS.computeIfAbsent(type, key -> {
			List<Clock> clocks = new ArrayList<>();
			addClock(clocks, key, "rotationalSpeed", "rotationOffset", 1 / 20.0F, 360.0F);
			addClock(clocks, key, "speedU", "offsetU", 1.0F, 1.0F);
			addClock(clocks, key, "speedV", "offsetV", 1.0F, 1.0F);
			return clocks;
		});
	}

	private static void addClock(List<Clock> clocks, Class<?> type, String speed, String offset, float perTick, float wrap) {
		try {
			clocks.add(new Clock(type.getField(speed), type.getField(offset), perTick, wrap));
		} catch (NoSuchFieldException e) {
			// not one of those
		}
	}

	private static void stop(Instance instance, float time, List<Stopped> stopped) {
		for (Clock clock : clocks(instance.getClass())) {
			try {
				float speed = clock.speed.getFloat(instance);
				if (speed != 0) {
					float offset = clock.offset.getFloat(instance);
					float at = (float) ((offset + (double) speed * clock.perTick * time) % clock.wrap);
					clock.speed.setFloat(instance, 0.0F);
					clock.offset.setFloat(instance, at);
					instance.setChanged();
					stopped.add(new Stopped(instance, clock, speed, offset, at));
				}
			} catch (IllegalAccessException e) {
				HearthAndHeritage.LOGGER.warn("Could not stop {}", instance.getClass(), e);
			}
		}
	}

	private static void resume(Stopped stopped) {
		try {
			// Unless it was set to something else in the meantime.
			if (stopped.clock.speed.getFloat(stopped.instance) == 0 && stopped.clock.offset.getFloat(stopped.instance) == stopped.stoppedOffset) {
				stopped.clock.speed.setFloat(stopped.instance, stopped.speed);
				stopped.clock.offset.setFloat(stopped.instance, stopped.offset);
				stopped.instance.setChanged();
			}
		} catch (IllegalAccessException e) {
			HearthAndHeritage.LOGGER.warn("Could not resume {}", stopped.instance.getClass(), e);
		}
	}

	/** A visual keeps its instances in fields of its own, on their own, in lists, or in helpers and visuals within. */
	private static void instances(@Nullable Object holder, Set<Object> seen, Consumer<Instance> found) {
		if (holder == null || holder instanceof BlockEntity || holder instanceof Entity || !seen.add(holder)) {
			return;
		}
		switch (holder) {
			case Instance instance -> found.accept(instance);
			case Iterable<?> many -> many.forEach(one -> instances(one, seen, found));
			case Map<?, ?> many -> many.values().forEach(one -> instances(one, seen, found));
			case Object[] many -> {
				for (Object one : many) {
					instances(one, seen, found);
				}
			}
			default -> {
				for (Field field : fields(holder.getClass())) {
					try {
						instances(field.get(holder), seen, found);
					} catch (IllegalAccessException e) {
						HearthAndHeritage.LOGGER.warn("Could not look into {}", field, e);
					}
				}
			}
		}
	}

	/** Only looks into classes that draw, not into models, levels or Flywheel's engine. */
	private static List<Field> fields(Class<?> type) {
		return FIELDS.computeIfAbsent(type, key -> {
			String name = key.getName();
			boolean draws = Visual.class.isAssignableFrom(key)
					|| name.startsWith("com.zurrtum.create.client.") && !name.startsWith("com.zurrtum.create.client.flywheel.") && !name.startsWith("com.zurrtum.create.client.catnip.");
			List<Field> fields = new ArrayList<>();
			for (Class<?> part = draws ? key : null; part != null && part != Object.class; part = part.getSuperclass()) {
				for (Field field : part.getDeclaredFields()) {
					if (!field.getType().isPrimitive() && !Modifier.isStatic(field.getModifiers()) && !field.getType().getName().startsWith("net.minecraft.") && field.trySetAccessible()) {
						fields.add(field);
					}
				}
			}
			return fields;
		});
	}
}

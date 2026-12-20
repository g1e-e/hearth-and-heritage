package dev.g1ee.hearthandheritage.platform;

import com.mojang.serialization.Codec;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.ValueInput;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Persistent per-entity data (Fabric data attachments), with nullable get/set/remove semantics:
 * {@link Key#get} returns null when the entity has no value (it never creates one),
 * {@link Key#getOrCreate} creates the initial value.
 */
public final class PlayerData {
	private static final List<Key<?>> KEYS = new ArrayList<>();
	/** Where the NeoForge version of this mod stored its attachments in entity data (migration of its worlds). */
	private static final String NEOFORGE_ATTACHMENTS = "neoforge:attachments";

	private PlayerData() {
	}

	/** A persistent attachment that is copied to the new player entity on death (and on any respawn). */
	public static <T> Key<T> persistent(String name, Codec<T> codec, @Nullable Supplier<T> initializer) {
		return persistent(name, codec, initializer, true);
	}

	/** A persistent attachment; copied to the new player entity on death only when {@code copyOnDeath}. */
	public static <T> Key<T> persistent(String name, Codec<T> codec, @Nullable Supplier<T> initializer, boolean copyOnDeath) {
		AttachmentType<T> type = AttachmentRegistry.create(HearthAndHeritage.id(name), builder -> {
			builder.persistent(codec);
			if (copyOnDeath) {
				builder.copyOnDeath();
			}
			if (initializer != null) {
				builder.initializer(initializer);
			}
		});
		Key<T> key = new Key<>(HearthAndHeritage.id(name).toString(), codec, type);
		KEYS.add(key);
		return key;
	}

	/**
	 * After an entity loads: values saved by the NeoForge version of this mod (under
	 * {@code neoforge:attachments}, each as {@code {value: ...}}) are taken over when the entity has no
	 * Fabric value yet.
	 */
	public static void migrateNeoForge(Entity entity, ValueInput input) {
		Optional<ValueInput> neo = input.child(NEOFORGE_ATTACHMENTS);
		if (neo.isEmpty()) {
			return;
		}
		for (Key<?> key : KEYS) {
			key.migrate(entity, neo.get());
		}
	}

	public static final class Key<T> {
		private final String id;
		private final Codec<T> codec;
		private final AttachmentType<T> type;

		private Key(String id, Codec<T> codec, AttachmentType<T> type) {
			this.id = id;
			this.codec = codec;
			this.type = type;
		}

		public @Nullable T get(Entity entity) {
			return entity.getAttached(this.type);
		}

		public T getOrCreate(Entity entity) {
			return entity.getAttachedOrCreate(this.type);
		}

		public boolean has(Entity entity) {
			return entity.hasAttached(this.type);
		}

		public void set(Entity entity, @Nullable T value) {
			if (value == null) {
				this.remove(entity);
			} else {
				entity.setAttached(this.type, value);
			}
		}

		public void remove(Entity entity) {
			entity.removeAttached(this.type);
		}

		private void migrate(Entity entity, ValueInput neo) {
			if (!this.has(entity)) {
				neo.child(this.id).flatMap(value -> value.read("value", this.codec)).ifPresent(value -> this.set(entity, value));
			}
		}
	}
}

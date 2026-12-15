package dev.g1ee.hearthandheritage.platform;

import com.mojang.serialization.Codec;
import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.ValueInput;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Persistent per-entity data (NeoForge data attachments), with the same nullable get/set/remove
 * semantics the mod used on Fabric: {@link Key#get} returns null when the entity has no value
 * (it never creates one), {@link Key#getOrCreate} creates the initial value.
 */
public final class PlayerData {
	private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, HearthAndHeritage.MOD_ID);
	private static final List<Key<?>> KEYS = new ArrayList<>();
	/** Where Fabric's data attachment API stored attachments in entity data (migration of old worlds). */
	private static final String FABRIC_ATTACHMENTS = "fabric:attachments";

	private PlayerData() {
	}

	/** A persistent attachment that is copied to the new player entity on death (and on any respawn). */
	public static <T> Key<T> persistent(String name, Codec<T> codec, @Nullable Supplier<T> initializer) {
		Supplier<T> defaults = initializer != null ? initializer : () -> {
			throw new IllegalStateException("No initial value for attachment " + name);
		};
		var holder = ATTACHMENTS.register(name, () -> AttachmentType.builder(defaults)
				.serialize(codec.fieldOf("value"))
				.copyOnDeath()
				.build());
		Key<T> key = new Key<>(HearthAndHeritage.id(name).toString(), codec, holder);
		KEYS.add(key);
		return key;
	}

	public static void register(IEventBus modBus) {
		ATTACHMENTS.register(modBus);
	}

	/**
	 * After an entity loads: values saved by the Fabric version of this mod (under
	 * {@code fabric:attachments}) are taken over when the entity has no NeoForge value yet.
	 */
	public static void migrateFabric(Entity entity, ValueInput input) {
		Optional<ValueInput> fabric = input.child(FABRIC_ATTACHMENTS);
		if (fabric.isEmpty()) {
			return;
		}
		for (Key<?> key : KEYS) {
			key.migrate(entity, fabric.get());
		}
	}

	public static final class Key<T> {
		private final String id;
		private final Codec<T> codec;
		private final Supplier<AttachmentType<T>> type;

		@SuppressWarnings("unchecked")
		private Key(String id, Codec<T> codec, Supplier<? extends AttachmentType<?>> type) {
			this.id = id;
			this.codec = codec;
			this.type = (Supplier<AttachmentType<T>>) (Supplier<?>) type;
		}

		public @Nullable T get(Entity entity) {
			AttachmentType<T> attachment = this.type.get();
			return entity.hasData(attachment) ? entity.getData(attachment) : null;
		}

		public T getOrCreate(Entity entity) {
			return entity.getData(this.type.get());
		}

		public boolean has(Entity entity) {
			return entity.hasData(this.type.get());
		}

		public void set(Entity entity, @Nullable T value) {
			if (value == null) {
				this.remove(entity);
			} else {
				entity.setData(this.type.get(), value);
			}
		}

		public void remove(Entity entity) {
			entity.removeData(this.type.get());
		}

		private void migrate(Entity entity, ValueInput fabric) {
			if (!this.has(entity)) {
				fabric.read(this.id, this.codec).ifPresent(value -> this.set(entity, value));
			}
		}
	}
}

package dev.g1ee.hearthandheritage.heritage.artifice.beacon;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Optional;

/**
 * One orbiting thing: a single item, or a picked-up block (its state, rendered as a block, plus its item
 * form, which is what the player gets back). Orbiters are future ammo: see
 * {@link BeaconOrbits#takeRandom} and {@link BeaconOrbits#take}.
 */
public final class Orbiter {
	public static final Codec<Orbiter> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			ItemStack.CODEC.fieldOf("item").forGetter(Orbiter::stack),
			BlockState.CODEC.optionalFieldOf("block").forGetter(o -> Optional.ofNullable(o.block()))
	).apply(instance, (stack, block) -> new Orbiter(stack, block.orElse(null))));

	public static final StreamCodec<RegistryFriendlyByteBuf, Orbiter> STREAM_CODEC = StreamCodec.composite(
			ItemStack.STREAM_CODEC, Orbiter::stack,
			ByteBufCodecs.optional(ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY)), o -> Optional.ofNullable(o.block()),
			ByteBufCodecs.VAR_LONG, o -> o.id,
			ByteBufCodecs.optional(Vec3.STREAM_CODEC), o -> Optional.ofNullable(o.entryFrom),
			ByteBufCodecs.LONG, o -> o.entryTick,
			(stack, block, id, from, tick) -> new Orbiter(stack, block.orElse(null), id, from.orElse(null), tick));

	private final ItemStack stack;
	private final @Nullable BlockState block;
	/** Server only, not saved: entity id to the game tick until which this orbiter can't damage it again. */
	final Int2LongOpenHashMap cooldowns = new Int2LongOpenHashMap();
	/** Stable identity for clients (tracks entry animations across snapshots); assigned on the server, synced, saved. */
	private long id;
	/** Where the entry animation starts (world position), or null. Not saved. */
	private @Nullable Vec3 entryFrom;
	/** Game tick the entry animation starts; clients ignore it once it is older than the flight. Not saved. */
	private long entryTick = Long.MIN_VALUE;

	public Orbiter(ItemStack stack, @Nullable BlockState block) {
		this(stack, block, 0L, null, Long.MIN_VALUE);
	}

	private Orbiter(ItemStack stack, @Nullable BlockState block, long id, @Nullable Vec3 entryFrom, long entryTick) {
		this.stack = stack.copyWithCount(Math.max(1, stack.getCount()));
		this.block = block;
		this.id = id;
		this.entryFrom = entryFrom;
		this.entryTick = entryTick;
	}

	public long id() {
		return this.id;
	}

	void assignId(long id) {
		if (this.id == 0L) {
			this.id = id;
		}
	}

	/** Starts the entry animation from {@code from} at game tick {@code tick}. */
	void startEntry(Vec3 from, long tick) {
		this.entryFrom = from;
		this.entryTick = tick;
	}

	public @Nullable Vec3 entryFrom() {
		return this.entryFrom;
	}

	public long entryTick() {
		return this.entryTick;
	}

	/** The item form (a copy is what the player gets back). Count 1. */
	/** An independent copy (copied stack; the block state is immutable). */
	Orbiter snapshot() {
		return new Orbiter(this.stack, this.block, this.id, this.entryFrom, this.entryTick);
	}

	public ItemStack stack() {
		return this.stack;
	}

	/** The picked-up block state, or null for an item orbiter. */
	public @Nullable BlockState block() {
		return this.block;
	}

	public boolean isBlock() {
		return this.block != null;
	}

	public double hitRadius() {
		return this.isBlock() ? BeaconOrbitConfig.BLOCK_HIT_RADIUS : BeaconOrbitConfig.ITEM_HIT_RADIUS;
	}

	/** Whether this orbiter may damage the entity now; if so, starts its cooldown. */
	public boolean tryCooldown(int entityId, long now) {
		long until = this.cooldowns.getOrDefault(entityId, Long.MIN_VALUE);
		if (now < until) {
			return false;
		}
		if (this.cooldowns.size() > 64) {
			this.cooldowns.values().removeIf(t -> t <= now);
		}
		this.cooldowns.put(entityId, now + BeaconOrbitConfig.DAMAGE_COOLDOWN_TICKS);
		return true;
	}
}

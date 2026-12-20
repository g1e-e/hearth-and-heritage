package dev.g1ee.hearthandheritage.heritage.artifice.beacon;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.g1ee.hearthandheritage.HearthAndHeritage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import java.util.Optional;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * World SavedData for blocks placed by the beacon's right-click line: the pending returns (owner,
 * dimension, position, placed state, what was there before, expiry) and the blocks waiting to be handed
 * to an owner who is offline.
 */
public final class BeaconLineReturns extends SavedData {
	/** A placed line block that returns at {@code expire} (overworld game time). */
	/**
	 * A placed line block that returns at {@code expire} (overworld game time). {@code temporary}: the cell
	 * held an obstacle that destruction mode replaced temporarily; {@code replaced} is its saved state and
	 * {@code replacedNbt} its block entity's full NBT, restored when the line block leaves.
	 */
	public record Pending(UUID owner, ResourceKey<Level> dimension, BlockPos pos, BlockState placed, BlockState original, long expire,
			boolean temporary, Optional<BlockState> replaced, Optional<CompoundTag> replacedNbt, Optional<Part> part) {
		static final Codec<Pending> CODEC = RecordCodecBuilder.create(i -> i.group(
				UUIDUtil.CODEC.fieldOf("owner").forGetter(Pending::owner),
				Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(Pending::dimension),
				BlockPos.CODEC.fieldOf("pos").forGetter(Pending::pos),
				BlockState.CODEC.fieldOf("placed").forGetter(Pending::placed),
				BlockState.CODEC.fieldOf("original").forGetter(Pending::original),
				Codec.LONG.fieldOf("expire").forGetter(Pending::expire),
				Codec.BOOL.optionalFieldOf("temporary", false).forGetter(Pending::temporary),
				BlockState.CODEC.optionalFieldOf("replaced").forGetter(Pending::replaced),
				CompoundTag.CODEC.optionalFieldOf("replaced_nbt").forGetter(Pending::replacedNbt),
				Part.CODEC.optionalFieldOf("part").forGetter(Pending::part)
		).apply(i, Pending::new));

		public Pending(UUID owner, ResourceKey<Level> dimension, BlockPos pos, BlockState placed, BlockState original, long expire) {
			this(owner, dimension, pos, placed, original, expire, false, Optional.empty(), Optional.empty(), Optional.empty());
		}

		public Pending(UUID owner, ResourceKey<Level> dimension, BlockPos pos, BlockState placed, BlockState original, long expire,
				boolean temporary, Optional<BlockState> replaced, Optional<CompoundTag> replacedNbt) {
			this(owner, dimension, pos, placed, original, expire, temporary, replaced, replacedNbt, Optional.empty());
		}
	}

	/** The second cell of a multi-part line block (a door's other half, a bed's other part). */
	public record Part(BlockPos pos, BlockState placed, BlockState original, boolean temporary, Optional<BlockState> replaced, Optional<CompoundTag> replacedNbt) {
		static final Codec<Part> CODEC = RecordCodecBuilder.create(i -> i.group(
				BlockPos.CODEC.fieldOf("pos").forGetter(Part::pos),
				BlockState.CODEC.fieldOf("placed").forGetter(Part::placed),
				BlockState.CODEC.optionalFieldOf("original", net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()).forGetter(Part::original),
				Codec.BOOL.optionalFieldOf("temporary", false).forGetter(Part::temporary),
				BlockState.CODEC.optionalFieldOf("replaced").forGetter(Part::replaced),
				CompoundTag.CODEC.optionalFieldOf("replaced_nbt").forGetter(Part::replacedNbt)
		).apply(i, Part::new));
	}

	/** A returned block waiting for its offline owner. */
	public record Delivery(UUID owner, ItemStack stack, BlockState state) {
		static final Codec<Delivery> CODEC = RecordCodecBuilder.create(i -> i.group(
				UUIDUtil.CODEC.fieldOf("owner").forGetter(Delivery::owner),
				ItemStack.CODEC.fieldOf("stack").forGetter(Delivery::stack),
				BlockState.CODEC.fieldOf("state").forGetter(Delivery::state)
		).apply(i, Delivery::new));
	}

	private static final Codec<BeaconLineReturns> CODEC = RecordCodecBuilder.create(i -> i.group(
			Pending.CODEC.listOf().optionalFieldOf("pending", List.of()).forGetter(d -> d.pending),
			Delivery.CODEC.listOf().optionalFieldOf("deliveries", List.of()).forGetter(d -> d.deliveries)
	).apply(i, BeaconLineReturns::new));

	private static final SavedDataType<BeaconLineReturns> TYPE = new SavedDataType<>(
			HearthAndHeritage.id("lodestone_line_returns"), BeaconLineReturns::new, CODEC, null);

	final List<Pending> pending;
	final List<Delivery> deliveries;

	public BeaconLineReturns() {
		this(List.of(), List.of());
	}

	private BeaconLineReturns(List<Pending> pending, List<Delivery> deliveries) {
		this.pending = new ArrayList<>(pending);
		this.deliveries = new ArrayList<>(deliveries);
	}

	public static BeaconLineReturns get(MinecraftServer server) {
		return server.getDataStorage().computeIfAbsent(TYPE);
	}

	public List<Pending> pending() {
		return this.pending;
	}

	public List<Delivery> deliveries() {
		return this.deliveries;
	}
}

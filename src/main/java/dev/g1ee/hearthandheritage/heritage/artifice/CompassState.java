package dev.g1ee.hearthandheritage.heritage.artifice;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/**
 * Per-player recovery compass state (persistent player attachment, kept across relogs and death).
 * Field names follow the spec: {@code pos} is where the next right click teleports the player,
 * {@code posLook} is the looked-at placement target saved with it, and the selection is either a
 * block (dimension + position) or an entity (UUID). Never more than one selection.
 */
final class CompassState {
	/** A saved player position: dimension, exact feet position and view rotation. */
	record SavedPos(ResourceKey<Level> dimension, Vec3 position, float yRot, float xRot) {
		static final Codec<SavedPos> CODEC = RecordCodecBuilder.create(i -> i.group(
				Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(SavedPos::dimension),
				Vec3.CODEC.fieldOf("position").forGetter(SavedPos::position),
				Codec.FLOAT.fieldOf("y_rot").forGetter(SavedPos::yRot),
				Codec.FLOAT.fieldOf("x_rot").forGetter(SavedPos::xRot)
		).apply(i, SavedPos::new));
	}

	/**
	 * A saved look target, enough to replay a player placement there later: the dimension, the hit
	 * block and face (for a miss: the cell at max range and the face pointing back at the player), the
	 * exact hit point (slab half, stair half and similar read it) and the view rotation (logs, stairs,
	 * doors, pistons and similar read it).
	 */
	record SavedLook(ResourceKey<Level> dimension, BlockPos blockPos, Direction face, Vec3 location, boolean miss, float yRot, float xRot) {
		static final Codec<SavedLook> CODEC = RecordCodecBuilder.create(i -> i.group(
				Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(SavedLook::dimension),
				BlockPos.CODEC.fieldOf("block").forGetter(SavedLook::blockPos),
				Direction.CODEC.fieldOf("face").forGetter(SavedLook::face),
				Vec3.CODEC.fieldOf("location").forGetter(SavedLook::location),
				Codec.BOOL.optionalFieldOf("miss", false).forGetter(SavedLook::miss),
				Codec.FLOAT.fieldOf("y_rot").forGetter(SavedLook::yRot),
				Codec.FLOAT.fieldOf("x_rot").forGetter(SavedLook::xRot)
		).apply(i, SavedLook::new));
	}

	static final Codec<CompassState> CODEC = RecordCodecBuilder.create(i -> i.group(
			SavedPos.CODEC.optionalFieldOf("pos").forGetter(s -> Optional.ofNullable(s.pos)),
			SavedLook.CODEC.optionalFieldOf("pos_look").forGetter(s -> Optional.ofNullable(s.posLook)),
			GlobalPos.CODEC.optionalFieldOf("selected_block").forGetter(s -> Optional.ofNullable(s.selectedBlock)),
			UUIDUtil.CODEC.optionalFieldOf("selected_entity").forGetter(s -> Optional.ofNullable(s.selectedEntity)),
			Codec.INT.optionalFieldOf("cooldown_ticks", 0).forGetter(s -> s.cooldownTicks)
	).apply(i, CompassState::fromCodec));

	@Nullable SavedPos pos;
	@Nullable SavedLook posLook;
	@Nullable GlobalPos selectedBlock;
	@Nullable UUID selectedEntity;
	/** Server ticks left on the death-save cooldown (persisted, counted down for online players). 0 = ready. */
	int cooldownTicks;
	/** Not persisted: game time of the last accepted right click (packet spam guard). */
	long lastUse = -1_000_000L;

	CompassState() {
	}

	private static CompassState fromCodec(Optional<SavedPos> pos, Optional<SavedLook> look, Optional<GlobalPos> block, Optional<UUID> entity, int cooldownTicks) {
		CompassState state = new CompassState();
		state.pos = pos.orElse(null);
		state.posLook = look.orElse(null);
		state.selectedBlock = block.orElse(null);
		// One selection at most; a block wins over a stale entity if a save somehow has both.
		state.selectedEntity = state.selectedBlock == null ? entity.orElse(null) : null;
		state.cooldownTicks = Math.max(0, cooldownTicks);
		return state;
	}

	boolean hasSelection() {
		return this.selectedBlock != null || this.selectedEntity != null;
	}

	void selectBlock(GlobalPos block) {
		this.selectedBlock = block;
		this.selectedEntity = null;
	}

	void selectEntity(UUID entity) {
		this.selectedEntity = entity;
		this.selectedBlock = null;
	}

	void clearSelection() {
		this.selectedBlock = null;
		this.selectedEntity = null;
	}
}

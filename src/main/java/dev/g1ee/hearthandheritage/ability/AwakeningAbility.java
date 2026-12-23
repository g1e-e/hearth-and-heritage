package dev.g1ee.hearthandheritage.ability;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * Pressing the ability button enters the awakening; pressing it again ends it. While awakened, a
 * vertical hotbar with one slot per {@link AwakeningSkill} appears, scrolling picks the slot, and
 * clicks (with movement conditions) fire the selected skill. Dying, logging out, changing heritage
 * or running past {@link #maxDurationTicks()} also ends it. The cooldown starts when it ends.
 */
public non-sealed class AwakeningAbility extends Ability {
	public static final int MAX_SKILLS = 9;

	private final List<Optional<AwakeningSkill>> skills;
	private final int maxDurationTicks;

	/** @param maxDurationTicks how long it can last, or 0 for no limit */
	public AwakeningAbility(int cooldownTicks, int maxDurationTicks, List<AwakeningSkill> skills) {
		super(cooldownTicks);
		if (skills.isEmpty() || skills.size() > MAX_SKILLS) {
			throw new IllegalArgumentException("An awakening needs 1 to " + MAX_SKILLS + " skills");
		}
		this.skills = skills.stream().map(Optional::of).toList();
		this.maxDurationTicks = checkDuration(maxDurationTicks);
	}

	/** For an awakening whose slots depend on the player: override {@link #slots}. */
	protected AwakeningAbility(int cooldownTicks, int maxDurationTicks) {
		super(cooldownTicks);
		this.skills = List.of();
		this.maxDurationTicks = checkDuration(maxDurationTicks);
	}

	private static int checkDuration(int maxDurationTicks) {
		if (maxDurationTicks < 0) {
			throw new IllegalArgumentException("Negative duration");
		}
		return maxDurationTicks;
	}

	/**
	 * The hotbar slots this player has right now, at most {@link #MAX_SKILLS}; an empty one can be
	 * selected but does nothing. Asked on both sides, and may change while awakened.
	 */
	public List<Optional<AwakeningSkill>> slots(Player player) {
		return skills;
	}

	/**
	 * Whether the first slot is apart from the others, like the offhand slot is from the hotbar: drawn
	 * separately, and selected with the swap-offhand key instead of by scrolling or with a number key.
	 */
	public boolean firstSlotSeparate(Player player) {
		return false;
	}

	/** The slot selected when the awakening starts: the first one that is not separate. */
	public final int firstSlot(Player player) {
		return firstSlotSeparate(player) ? 1 : 0;
	}

	/** Why the player cannot awaken right now, shown to them, or null when they can. */
	public @Nullable Component whyNot(ServerPlayer player) {
		return null;
	}

	public int maxDurationTicks() {
		return maxDurationTicks;
	}

	public void onEnter(ServerPlayer player) {
	}

	public void onExit(ServerPlayer player) {
	}

	/** Called each time one of the skill's bindings fires. */
	public void onFired(ServerPlayer player, AwakeningSkill skill) {
	}

	/** Called every server tick while awakened, with the ticks since it started. */
	public void tick(ServerPlayer player, int awakenedTicks) {
	}
}
